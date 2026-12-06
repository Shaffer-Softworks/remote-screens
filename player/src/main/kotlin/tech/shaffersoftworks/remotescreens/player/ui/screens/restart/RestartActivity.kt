package tech.shaffersoftworks.remotescreens.player.ui.screens.restart

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import tech.shaffersoftworks.remotescreens.player.MainActivity
import timber.log.Timber

/**
 * Restarts the app for Home Assistant's Restart app button.
 *
 * It runs in its own process (`:restart` in the manifest), so it outlives the process it replaces: it ends the old
 * process, opens [MainActivity] again in a fresh one, and ends itself. [MainActivity] is `singleTask`, so it comes
 * back in the same task, and a kiosk lock puts itself back when it resumes.
 *
 * @see tech.shaffersoftworks.remotescreens.player.ui.screens.player.PlayerEvent.RestartApp
 */
class RestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val oldPid = intent.getIntExtra(EXTRA_OLD_PID, NO_PID)

        if (oldPid != NO_PID && oldPid != Process.myPid()) Process.killProcess(oldPid)

        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
        Process.killProcess(Process.myPid())
    }

    companion object {
        private const val EXTRA_OLD_PID = "old_pid"
        private const val NO_PID = -1
        private const val RESTART_PROCESS_SUFFIX = ":restart"

        /** Restarts the app from [activity], which must be in the foreground to open another activity. */
        fun restart(activity: Activity) {
            Timber.i("Restarting the app for Home Assistant")

            activity.startActivity(
                Intent(activity, RestartActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_OLD_PID, Process.myPid()),
            )

            // The old activity is not finished: under a kiosk lock that could end the locked task. Its record stays,
            // and the fresh process brings it back.
            Runtime.getRuntime().exit(0)
        }

        /** Whether this process is the short-lived restart process, which must not start the player's services. */
        fun isRestartProcess(context: Context): Boolean {
            val activityManager = context.getSystemService(ActivityManager::class.java) ?: return false

            val processName = activityManager.runningAppProcesses
                ?.firstOrNull { it.pid == Process.myPid() }
                ?.processName

            return processName?.endsWith(RESTART_PROCESS_SUFFIX) == true
        }
    }
}
