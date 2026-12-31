package dev.moguri.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Adds a computer by its tailnet address or by the QR code Moguri shows. A link from another app only pre-fills the address: the person
 * always confirms. A code the person just scanned needs no second yes.
 */
class SetupActivity : ComponentActivity() {
    private lateinit var address: EditText
    private lateinit var name: EditText
    private lateinit var error: TextView
    private val scanner = registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::scanned)
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openScanner() else showError(R.string.scan_denied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        findViewById<View>(R.id.root).padForSystemBars()
        address = findViewById(R.id.address)
        name = findViewById(R.id.name)
        error = findViewById(R.id.address_error)

        val fromLink = intent.getStringExtra(EXTRA_LINK)
        if (fromLink != null) findViewById<TextView>(R.id.setup_body).setText(R.string.setup_confirm_link)
        if (savedInstanceState == null) address.setText(fromLink.orEmpty())

        findViewById<Button>(R.id.connect).setOnClickListener { connect() }
        findViewById<Button>(R.id.scan).apply {
            visibility = if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) View.VISIBLE else View.GONE
            setOnClickListener { scan() }
        }
        name.setOnEditorActionListener { _, actionId, _ ->
            (actionId == EditorInfo.IME_ACTION_GO).also { if (it) connect() }
        }
    }

    private fun connect() {
        when (val parsed = GatewayUrl.parse(address.text.toString())) {
            is GatewayInput.Invalid -> showError(messageFor(parsed.reason))
            is GatewayInput.Valid -> add(parsed)
        }
    }

    private fun add(computer: GatewayInput.Valid) {
        val computers = ComputerStore(this)
        computers.put(computer.origin, name.text.toString())
        computers.select(computer.origin)
        startActivity(MainActivity.open(this, computer.startUrl))
        finish()
    }

    private fun scan() {
        error.visibility = View.GONE
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openScanner() else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun openScanner() = scanner.launch(Intent(this, ScanActivity::class.java))

    private fun scanned(result: ActivityResult) {
        if (result.resultCode == ScanActivity.RESULT_NO_CAMERA) return showError(R.string.scan_no_camera)
        val text = result.data?.getStringExtra(ScanActivity.EXTRA_CODE) ?: return
        GatewayUrl.scanned(text)?.let(::add) ?: showError(R.string.scan_other_code)
    }

    private fun showError(message: Int) {
        error.setText(message)
        error.visibility = View.VISIBLE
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
