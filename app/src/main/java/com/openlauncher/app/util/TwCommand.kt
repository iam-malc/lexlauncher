package com.openlauncher.app.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * Commands sent to TopWay's com.tw.service.xt CommandService (exported, no permission).
 * LexLauncher never talks to the MCU or the BT chip itself. Owner-sanctioned 2026-12-02.
 * - closeScreen/openScreen: the service switches the backlight via the MCU, like TopWay's button.
 * - btPlayMusic/btPre/btNext: the service relays them to com.tw.bt (it registers an
 *   IBTCallBack), which runs the same code as its own on-screen buttons.
 */
object TwCommand {
    // ponytail: raw transact instead of copying TopWay's AIDL files. Codes are
    // ITWCommandAidl.Stub.TRANSACTION_* read from the unit's com.tw.service.xt dex;
    // a firmware update that reorders the AIDL would break this.
    const val CLOSE_SCREEN  = 65
    const val OPEN_SCREEN   = 66
    const val BT_PLAY_PAUSE = 23   // btPlayMusic: probably a toggle, unconfirmed
    const val BT_PREV       = 24
    const val BT_NEXT       = 25
    // Volume (NAV-9, owner-approved 2026-12-09): xt does TWUtil.write(0x203, 1, n) / (0x203, 0, 1|0),
    // the same writes as TopWay's own slider and mute icon (plans/volume-notes.md, section 2)
    const val VOLUME_VALUE    = 45   // volumeValue(int n), no range check in xt
    const val SET_VOLUME_MUTE = 54   // setVolumeMute(boolean): AIDL writes it as int, 0 = false
    // getVolume(): xt does TWUtil.write(0x203, 255, 0), asking the MCU to re-send 0x203 (owner-approved 2026-12-10)
    const val GET_VOLUME      = 46
    private const val DESCRIPTOR = "com.tw.service.xt.aidl.ITWCommandAidl"
    private const val TAG = "LexTwCmd"

    /** Calls [done] on the main thread with whether TopWay accepted the command. */
    fun send(ctx: Context, code: Int, done: (Boolean) -> Unit) = send(ctx, code, null, done)

    /** As above, with one int argument written after the interface token (AIDL int / boolean). */
    fun send(ctx: Context, code: Int, arg: Int?, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val ok = runCatching {
                    val data = Parcel.obtain(); val reply = Parcel.obtain()
                    try {
                        data.writeInterfaceToken(DESCRIPTOR)
                        if (arg != null) data.writeInt(arg)
                        binder.transact(code, data, reply, 0)
                        reply.readException()
                    } finally { data.recycle(); reply.recycle() }
                }.onFailure { Log.w(TAG, "code $code failed", it) }.isSuccess
                Log.i(TAG, "code $code${if (arg != null) "($arg)" else ""} -> ${if (ok) "ok" else "failed"}")
                runCatching { app.unbindService(this) }
                // the shown state follows our press, not com.tw.bt's stale session (MediaListenerService.PlayHold)
                if (ok && code == BT_PLAY_PAUSE) com.openlauncher.app.service.MediaListenerService.notePlayPauseSent()
                done(ok)
            }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        val intent = Intent("com.tw.service.xt.CommandService.Bind").setPackage("com.tw.service.xt")
        val bound = runCatching { app.bindService(intent, conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) { Log.w(TAG, "TopWay command service not found"); done(false) }
    }
}
