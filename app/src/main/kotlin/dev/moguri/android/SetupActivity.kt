package dev.moguri.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity

/** Asks for the computer's tailnet address. A link from another app only pre-fills it: the person always confirms. */
class SetupActivity : ComponentActivity() {
    private lateinit var address: EditText
    private lateinit var error: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        findViewById<View>(R.id.root).padForSystemBars()
        address = findViewById(R.id.address)
        error = findViewById(R.id.address_error)

        val fromLink = intent.getStringExtra(EXTRA_LINK)
        if (fromLink != null) findViewById<TextView>(R.id.setup_body).setText(R.string.setup_confirm_link)
        if (savedInstanceState == null) address.setText(fromLink ?: GatewayStore(this).origin().orEmpty())

        findViewById<Button>(R.id.connect).setOnClickListener { connect() }
        address.setOnEditorActionListener { _, actionId, _ ->
            (actionId == EditorInfo.IME_ACTION_GO).also { if (it) connect() }
        }
    }

    private fun connect() {
        when (val parsed = GatewayUrl.parse(address.text.toString())) {
            is GatewayInput.Invalid -> {
                error.setText(messageFor(parsed.reason))
                error.visibility = View.VISIBLE
            }
            is GatewayInput.Valid -> {
                GatewayStore(this).save(parsed.origin)
                startActivity(MainActivity.open(this, parsed.startUrl))
                finish()
            }
        }
    }

    private fun messageFor(reason: GatewayInput.Reason): Int = when (reason) {
        GatewayInput.Reason.EMPTY -> R.string.error_empty
        GatewayInput.Reason.MALFORMED -> R.string.error_malformed
        GatewayInput.Reason.NOT_HTTPS -> R.string.error_not_https
        GatewayInput.Reason.NO_HOST -> R.string.error_no_host
        GatewayInput.Reason.CREDENTIALS -> R.string.error_credentials
    }

    companion object {
        private const val EXTRA_LINK = "dev.moguri.android.LINK"

        fun confirmLink(context: Context, link: String): Intent =
            Intent(context, SetupActivity::class.java).putExtra(EXTRA_LINK, link)
    }
}
