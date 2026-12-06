package dev.moguri.android

import android.view.View
import android.view.WindowInsets

/** Edge-to-edge is enforced from targetSdk 35: keep content clear of the system bars, cutouts and the keyboard. */
fun View.padForSystemBars() {
    setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsets.CONSUMED
    }
    requestApplyInsets()
}
