package tech.shaffersoftworks.remotescreens.player.utils

import android.util.Log
import tech.shaffersoftworks.remotescreens.player.data.diagnostics.AppLog

/** Commits the crash to the add-on log queue before handing it to the platform, which ends the process. */
@Suppress("TooGenericExceptionCaught")
class UnCaughtExceptionHandler(
    private val defaultHandler: Thread.UncaughtExceptionHandler?,
    private val appLog: AppLog,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            appLog.persistCrash(thread, error)
        } catch (internalError: Throwable) {
            Log.e("UncaughtException", "Could not record the uncaught exception", internalError)
        } finally {
            defaultHandler?.uncaughtException(thread, error)
        }
    }
}
