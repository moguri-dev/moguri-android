package dev.moguri.android

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity

/** What a bug report needs: the app, the phone, and what the app knows about the selected computer. */
class AboutActivity : ComponentActivity() {
    private var lines = emptyList<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<Button>(R.id.copy).setOnClickListener { copy() }
    }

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
            DateUtils.getRelativeTimeSpanString(contact.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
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
}
