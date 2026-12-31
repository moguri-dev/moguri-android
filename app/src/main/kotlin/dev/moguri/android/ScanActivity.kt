package dev.moguri.android

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Reads the QR code of Moguri's pairing screen. Pictures are only looked at in memory. [SetupActivity] asks for the camera first. */
class ScanActivity : ComponentActivity() {
    private val analyzer = Executors.newSingleThreadExecutor()
    private lateinit var hint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scan)
        findViewById<View>(R.id.root).padForSystemBars()
        hint = findViewById(R.id.scan_hint)
        findViewById<View>(R.id.cancel).setOnClickListener { finish() }
        val provider = ProcessCameraProvider.getInstance(this)
        provider.addListener({
            if (isFinishing || isDestroyed) return@addListener
            try {
                show(provider.get())
            } catch (error: ExecutionException) {
                failed(error)
            } catch (error: IllegalArgumentException) {
                failed(error)
            } catch (error: IllegalStateException) {
                failed(error)
            } catch (error: SecurityException) {
                failed(error)
            }
        }, mainExecutor)
    }

    private fun show(provider: ProcessCameraProvider) {
        val preview = Preview.Builder().build().also { it.surfaceProvider = findViewById<PreviewView>(R.id.preview).surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(analyzer, QrAnalyzer { text -> runOnUiThread { found(text) } })
        val camera = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        provider.unbindAll()
        provider.bindToLifecycle(this, camera, preview, analysis)
    }

    private fun found(text: String) {
        if (isFinishing || isDestroyed) return
        if (GatewayUrl.scanned(text) == null) return hint.setText(R.string.scan_other_code)
        setResult(RESULT_OK, Intent().putExtra(EXTRA_CODE, text))
        finish()
    }

    private fun failed(error: Exception) {
        Log.e(TAG, "The camera could not be started.", error)
        setResult(RESULT_NO_CAMERA)
        finish()
    }

    override fun onDestroy() {
        analyzer.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MoguriScan"
        const val EXTRA_CODE = "dev.moguri.android.CODE"
        const val RESULT_NO_CAMERA = RESULT_FIRST_USER
    }
}
