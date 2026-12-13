package dev.moguri.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import android.widget.Toast

/** Receives Android's answer to an update this app committed: its confirmation screen to show, or why it failed. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    Log.e(TAG, "Android asked for confirmation without a screen to show.")
                    return
                }
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (error: RuntimeException) {
                    Log.e(TAG, "Could not show Android's install confirmation.", error)
                    Toast.makeText(context, context.getString(R.string.update_failed, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
            else -> {
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                Log.e(TAG, "Android did not install the update: $reason")
                Toast.makeText(context, context.getString(R.string.update_failed, reason), Toast.LENGTH_LONG).show()
            }
        }
    }

    private companion object {
        const val TAG = "MoguriUpdate"
    }
}
