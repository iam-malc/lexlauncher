package com.openlauncher.app.nav

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the corner square shows (NAV-9). [fresh] = a 0x203 arrived in this process; until then
 * 50% / 25% / mute stay disabled. [duck] = the selected pill segment: 0, 50 or 25.
 */
data class CornerVolume(
    val level: Int = 0,
    val max: Int = 30,
    val muted: Boolean = false,
    val fresh: Boolean = false,
    val duck: Int = 0,
)

/**
 * The 50% / 25% / mute logic of the corner square, kept free of Android so it can be tested.
 * Input: [onReport] for every TopWay 0x203 (TwVolumeWatch). Output: [setLevel] = CommandService
 * volumeValue(n), [setMute] = setVolumeMute(b). Not thread-safe: call everything on one thread
 * (the main looper: TwVolumeWatch's handler and the overlay's taps both run there).
 *
 * Safety (plans/car-dashboard-tickets.md, NAV-9):
 * - nothing is sent before a fresh 0x203 in this process;
 * - [base] is always a level the MCU freshly reported, and no level above it is ever sent;
 * - outside a duck, nothing above the latest fresh level is sent (a new duck is ≤ that level).
 * Owner rules: while lowered, volume UP (any rise that isn't our echo) puts [base] straight back
 * and clears the pill; volume DOWN keeps stepping down and keeps [base] for a later up or re-tap.
 */
class VolumeDuck(
    private val setLevel: (Int) -> Unit,
    private val setMute: (Boolean) -> Unit,
    private val now: () -> Long,
    private val log: (String) -> Unit,
) {
    private val _state = MutableStateFlow(CornerVolume())
    val state: StateFlow<CornerVolume> = _state

    private var base = 0      // level from before the first duck tap; 0 = not lowered
    private var target = 0    // the lowered level we asked for
    private var sentLevel = -1
    private var sentFrom = -1  // the level when we sent: TopWay may ramp from here to [sentLevel]
    private var sentAt = 0L

    fun onReport(v: TwVolume) {
        val s = _state.value
        var next = s.copy(level = v.level, max = v.max, muted = v.muted, fresh = true)
        if (base > 0) {
            val prev = s.level   // fresh: a duck needs one
            when {
                !v.popup && now() - sentAt <= ECHO_MS && v.level in minOf(sentFrom, sentLevel)..maxOf(sentFrom, sentLevel) -> {
                    // our own set arriving (possibly as a firmware ramp); each step keeps the window open.
                    // A popup report (arg2 bit31 clear) is always the owner's steering wheel, never an
                    // echo: lexus.64 ate a wheel UP 1.1 s after a 25% tap as "echo" (10 Dec).
                    sentAt = now()
                    log("ignored echo ${v.level} (our set $sentFrom->$sentLevel)")
                }
                v.level == target -> log("ignored ${v.level}: already the lowered level")
                v.level == prev -> log("ignored re-send ${v.level} (unchanged)")
                v.level < prev -> {
                    // owner rule (10 Dec): volume DOWN while lowered keeps stepping down; base is kept
                    log("owner down $prev->${v.level} while ducked: stay lowered (base $base)")
                    target = v.level
                }
                else -> {
                    log("owner up $prev->${v.level} while ducked: restore $base")
                    send(base, base)
                    base = 0; target = 0
                    next = next.copy(duck = 0)
                }
            }
        }
        _state.value = next
    }

    /** A tap on the 50% ([pct] = 50) or 25% ([pct] = 25) segment. */
    fun tap(pct: Int) {
        val s = _state.value
        if (!s.fresh) { log("ignored $pct%: no fresh 0x203 yet"); return }
        if (base > 0 && s.duck == pct) {
            log("$pct% off: restore $base")
            send(base, base)
            base = 0; target = 0
            _state.value = s.copy(duck = 0)
            return
        }
        val from = if (base > 0) base else s.level
        if (from < 1) { log("ignored $pct%: level is $from"); return }
        val t = duckLevel(from, pct)
        log(if (base > 0) "switch ${s.duck}% -> $pct%: base=$from -> $t" else "duck $pct%: base=$from -> $t")
        base = from; target = t
        _state.value = s.copy(duck = pct)
        send(t, from)
    }

    fun toggleMute() {
        val s = _state.value
        if (!s.fresh) { log("ignored mute: no fresh 0x203 yet"); return }
        log("send setVolumeMute(${!s.muted})")
        setMute(!s.muted)
    }

    /** The last guard before the MCU: [ceiling] is a freshly reported level. */
    private fun send(n: Int, ceiling: Int) {
        if (n < 1 || n > ceiling) { log("BLOCKED volumeValue($n): outside 1..$ceiling"); return }
        log("send volumeValue($n)")
        sentFrom = _state.value.level; sentLevel = n; sentAt = now()
        setLevel(n)
    }

    companion object {
        const val ECHO_MS = 1_500L

        /** ceil(base × pct / 100), at least 1, never above [base]. 12 → 6 / 3, 6 → 3 / 2, 1 → 1. */
        fun duckLevel(base: Int, pct: Int): Int = ((base * pct + 99) / 100).coerceIn(1, base.coerceAtLeast(1))
    }
}
