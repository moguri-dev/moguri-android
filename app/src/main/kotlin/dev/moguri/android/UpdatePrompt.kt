package dev.moguri.android

import android.app.Activity
import android.app.AlertDialog

/** Proposes an update in a dialog while [activity] is on screen, at most once a day for the same version. */
class UpdatePrompt(private val activity: Activity) {
    private var dialog: AlertDialog? = null
    private val listener: (UpdateState) -> Unit = ::changed

    fun start() = activity.appUpdater.watch(listener)

    fun stop() = activity.appUpdater.unwatch(listener)

    fun close() {
        dialog?.dismiss()
    }

    private fun changed(state: UpdateState) {
        val updater = activity.appUpdater
        val (version, body) = when (state) {
            is UpdateState.Ready -> state.version to R.string.update_body_ready
            is UpdateState.Available -> state.version to R.string.update_body
            else -> return
        }
        if (activity.isFinishing || dialog?.isShowing == true || !updater.offerDue(version)) return
        updater.offered(version)
        dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_title, version))
            .setMessage(body)
            .setPositiveButton(R.string.update_install) { _, _ -> updater.install() }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }
}
