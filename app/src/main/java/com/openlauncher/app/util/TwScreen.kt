package com.openlauncher.app.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * TopWay's own screen off/on: the same closeScreen/openScreen commands its screen-off button
 * uses, sent to com.tw.service.xt's CommandService (exported, no permission). That service
 * passes them to the MCU, which switches the backlight; LexLauncher never talks to the MCU.
 * Sanctioned by the owner 2026-12-02 (option 1).
 */
object TwScreen {
    // ponytail: raw transact instead of copying TopWay's AIDL files. Codes are
    // ITWCommandAidl.Stub.TRANSACTION_closeScreen/openScreen read from the unit's
    // com.tw.service.xt dex; a firmware update that reorders the AIDL would break this.
    const val CLOSE = 65
    const val OPEN  = 66
    private const val DESCRIPTOR = "com.tw.service.xt.aidl.ITWCommandAidl"
    private const val TAG = "LexScreen"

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
