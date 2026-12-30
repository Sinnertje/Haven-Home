package nl.ourhaven.home

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/** De balk bovenin verbergen; vegen van boven laat hem even zien. */
fun Activity.verbergBovenbalk() {
    if (Build.VERSION.SDK_INT >= 28) {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    if (Build.VERSION.SDK_INT >= 30) {
        window.insetsController?.let {
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(WindowInsets.Type.statusBars())
        }
    } else {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}

/** Ruimte vrijhouden rond het cameragaatje. */
fun View.vrijVanCamera() {
    val left = paddingLeft
    val top = paddingTop
    val right = paddingRight
    val bottom = paddingBottom
    setOnApplyWindowInsetsListener { view, insets ->
        val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout else null
        if (Build.VERSION.SDK_INT >= 28) {
            view.setPadding(
                left + (cutout?.safeInsetLeft ?: 0), top + (cutout?.safeInsetTop ?: 0),
                right + (cutout?.safeInsetRight ?: 0), bottom
            )
        }
        insets
    }
}
