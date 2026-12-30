package cn.kindyear.kwatermarkcam.core.enterprise

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import cn.kindyear.kwatermarkcam.R
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.Size

/** Keep ZXing in charge of permissions, decoding and camera lifecycle. */
class EnterpriseScanActivity : CaptureActivity() {
    override fun initializeContent(): DecoratedBarcodeView {
        val scanner = super.initializeContent()
        fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
        val size =
            minOf(
                dp(270),
                resources.displayMetrics.widthPixels * 7 / 10,
                resources.displayMetrics.heightPixels / 2,
            )
        scanner.barcodeView.framingRectSize = Size(size, size)
        scanner.viewFinder.setLaserVisibility(false)
        scanner.viewFinder.setMaskColor(Color.argb(190, 17, 19, 21))
        scanner.addView(
            View(this).apply {
                background =
                    GradientDrawable().apply {
                        cornerRadius = dp(22).toFloat()
                        setStroke(dp(3), Color.rgb(255, 218, 71))
                    }
            },
            FrameLayout.LayoutParams(size, size, Gravity.CENTER),
        )
        scanner.addView(
            View(this).apply { setBackgroundColor(Color.rgb(255, 218, 71)) },
            FrameLayout.LayoutParams(size - dp(36), dp(2), Gravity.CENTER),
        )
        scanner.addView(
            TextView(this).apply {
                setText(R.string.scan_title)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                textSize = 18f
            },
            FrameLayout.LayoutParams(-1, dp(56), Gravity.TOP).apply { topMargin = dp(40) },
        )
        scanner.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.lucide_arrow_left)
                setColorFilter(Color.WHITE)
                setBackgroundColor(Color.TRANSPARENT)
                contentDescription = getString(R.string.back)
                setOnClickListener { finish() }
            },
            FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.START).apply {
                topMargin = dp(40)
            },
        )
        return scanner
    }
}
