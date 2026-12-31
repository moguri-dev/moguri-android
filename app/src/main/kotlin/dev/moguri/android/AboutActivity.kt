package dev.moguri.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity

/** What a bug report needs: the app, the phone, and what the app knows about the selected computer. Also the app's own updates. */
class AboutActivity : ComponentActivity() {
    private var lines = emptyList<Pair<String, String>>()
    private val updates: (UpdateState) -> Unit = ::showUpdate

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<Button>(R.id.copy).setOnClickListener { copy() }
        findViewById<Switch>(R.id.update_automatic).apply {
            isChecked = appUpdater.automatic
            setOnCheckedChangeListener { _, on -> appUpdater.automatic = on }
        }
        findViewById<Button>(R.id.update_check).setOnClickListener { appUpdater.checkNow() }
        findViewById<Button>(R.id.update_install).setOnClickListener { appUpdater.install() }
        if (savedInstanceState == null) installIfAsked(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        installIfAsked(intent)
    }

    private fun installIfAsked(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_INSTALL, false)) appUpdater.install()
    }

    override fun onStart() {
        super.onStart()
        appUpdater.watch(updates)
    }

    override fun onStop() {
        appUpdater.unwatch(updates)
        super.onStop()
    }

    private fun showUpdate(state: UpdateState) {
        val off = appUpdater.off
        findViewById<View>(R.id.update_controls).visibility = if (off == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.update_install).visibility = if (state is UpdateState.Ready || state is UpdateState.Available) View.VISIBLE else View.GONE
        findViewById<View>(R.id.update_check).isEnabled = state !is UpdateState.Checking && state !is UpdateState.Downloading && state !is UpdateState.Installing
        findViewById<TextView>(R.id.update_status).text = when (off) {
            AppUpdater.Off.DEBUG -> getString(R.string.updates_debug)
            AppUpdater.Off.OBTAINIUM -> getString(R.string.updates_obtainium)
            null -> updateText(state)
        }
    }

    private fun updateText(state: UpdateState): String = when (state) {
        UpdateState.Idle -> if (appUpdater.checkedAt == 0L) getString(R.string.updates_never_checked) else getString(R.string.updates_last_checked, ago(appUpdater.checkedAt))
        UpdateState.Checking -> getString(R.string.updates_checking)
        UpdateState.Current -> getString(R.string.updates_current, ago(appUpdater.checkedAt))
        is UpdateState.Available -> getString(R.string.updates_available, state.version)
        is UpdateState.Downloading -> getString(R.string.updates_downloading, state.version)
        is UpdateState.Ready -> if (state.problem == null) getString(R.string.updates_ready, state.version) else getString(R.string.updates_ready_problem, state.version, state.problem)
        is UpdateState.Installing -> getString(R.string.updates_installing, state.update.version)
        is UpdateState.Failed -> getString(R.string.updates_failed, state.reason)
    }

    private fun ago(time: Long): CharSequence = DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)

    override fun onResume() {
        super.onResume()
        lines = AboutDetails.rows(AppInfo.of(this), computer()).map { getString(label(it.field)) to (it.value ?: getString(R.string.about_unknown)) }
        val list = findViewById<ViewGroup>(R.id.details)
        list.removeAllViews()
        for ((label, value) in lines) {
            val row = layoutInflater.inflate(R.layout.item_about, list, false)
            row.findViewById<TextView>(R.id.label).text = label
            row.findViewById<TextView>(R.id.value).text = value
            list.addView(row)
        }
    }

    private fun computer(): AboutComputer? {
        val computers = ComputerStore(this)
        val computer = computers.current() ?: return null
        val notifications = NotificationStore(this)
        val link = notifications.link(computer.origin)
        return AboutComputer(
            name = computer.name,
            address = computer.origin.removePrefix("https://"),
            // Before the page reports it, a computer with notifications on still handed its version over with them.
            protocolVersion = computers.protocolVersion(computer.origin) ?: link?.protocolVersion,
            notifications = notificationsText(link != null, notifications.contact(computer.origin)),
        )
    }

    private fun notificationsText(on: Boolean, contact: Contact?): String = when {
        !on -> getString(R.string.about_notifications_off)
        contact == null -> getString(R.string.about_notifications_on)
        else -> getString(
            R.string.about_notifications_contact,
            ago(contact.at),
            getString(
                when (contact.state) {
                    GatewayConnection.State.REFUSED -> R.string.about_contact_refused
                    GatewayConnection.State.WAITING -> R.string.about_contact_waiting
                    GatewayConnection.State.CONNECTED, GatewayConnection.State.CONNECTING -> R.string.about_contact_connected
                },
            ),
        )
    }

    private fun label(field: AboutField): Int = when (field) {
        AboutField.VERSION -> R.string.about_version
        AboutField.BUILD -> R.string.about_build
        AboutField.PACKAGE -> R.string.about_package
        AboutField.ANDROID -> R.string.about_android
        AboutField.DEVICE -> R.string.about_device
        AboutField.WEBVIEW -> R.string.about_webview
        AboutField.USER_AGENT -> R.string.about_user_agent
        AboutField.COMPUTER -> R.string.about_computer
        AboutField.ADDRESS -> R.string.about_address
        AboutField.PROTOCOL -> R.string.about_protocol
        AboutField.NOTIFICATIONS -> R.string.about_notifications
    }

    private fun copy() {
        val text = AboutDetails.text(getString(R.string.about_app), lines)
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.about_app), text))
        // Android 13 and newer show their own confirmation of a copy.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(this, R.string.about_copied, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_INSTALL = "dev.moguri.android.INSTALL_UPDATE"

        /** Opens this screen and starts installing the update that is ready. */
        fun install(context: Context): Intent =
            Intent(context, AboutActivity::class.java).putExtra(EXTRA_INSTALL, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
