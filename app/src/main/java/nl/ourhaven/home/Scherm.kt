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
        // Zelf tekenen tot de randen, anders houdt Android de plek van de balk leeg.
        window.setDecorFitsSystemWindows(false)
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

/**
 * Ruimte vrijhouden voor de veegbalk onderin, de zijkanten en (als boven waar is) het cameragaatje.
 */
fun View.vrijVanCamera(boven: Boolean = true) {
    val left = paddingLeft
    val top = paddingTop
    val right = paddingRight
    val bottom = paddingBottom
    setOnApplyWindowInsetsListener { view, insets ->
        if (Build.VERSION.SDK_INT >= 30) {
            val camera = insets.getInsets(WindowInsets.Type.displayCutout())
            val bars = insets.getInsets(WindowInsets.Type.navigationBars())
            view.setPadding(
                left + maxOf(camera.left, bars.left), top + if (boven) camera.top else 0,
                right + maxOf(camera.right, bars.right), bottom + maxOf(camera.bottom, bars.bottom)
            )
        } else if (Build.VERSION.SDK_INT >= 28) {
            val camera = insets.displayCutout
            view.setPadding(
                left + (camera?.safeInsetLeft ?: 0), top + if (boven) camera?.safeInsetTop ?: 0 else 0,
                right + (camera?.safeInsetRight ?: 0), bottom
            )
        }
        insets
    }
    // Ook na het opnieuw opbouwen van het scherm de randen opnieuw doorgeven.
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = v.requestApplyInsets()
        override fun onViewDetachedFromWindow(v: View) = Unit
    })
}
