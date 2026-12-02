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
    private const val DESCRIPTOR = "com.tw.service.xt.aidl.ITWCommandAidl"
    private const val TAG = "LexTwCmd"

    /** Calls [done] on the main thread with whether TopWay accepted the command. */
    fun send(ctx: Context, code: Int, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val ok = runCatching {
                    val data = Parcel.obtain(); val reply = Parcel.obtain()
                    try {
                        data.writeInterfaceToken(DESCRIPTOR)
                        binder.transact(code, data, reply, 0)
                        reply.readException()
                    } finally { data.recycle(); reply.recycle() }
                }.onFailure { Log.w(TAG, "code $code failed", it) }.isSuccess
                Log.i(TAG, "code $code -> ${if (ok) "ok" else "failed"}")
                runCatching { app.unbindService(this) }
                done(ok)
            }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        val intent = Intent("com.tw.service.xt.CommandService.Bind").setPackage("com.tw.service.xt")
        val bound = runCatching { app.bindService(intent, conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) { Log.w(TAG, "TopWay command service not found"); done(false) }
    }
}
