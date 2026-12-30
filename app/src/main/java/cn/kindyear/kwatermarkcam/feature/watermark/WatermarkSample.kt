package cn.kindyear.kwatermarkcam.feature.watermark

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.watermark.WatermarkRenderer
import cn.kindyear.kwatermarkcam.domain.model.WatermarkSnapshot
import cn.kindyear.kwatermarkcam.domain.model.WatermarkStyle
import kotlin.math.min

/**
 * Zoomed crop of the exact portrait-photo watermark layout, without a separate Compose rendering
 * scheme.
 */
@Composable
fun WatermarkSample(
    renderer: WatermarkRenderer,
    snapshot: WatermarkSnapshot,
    modifier: Modifier = Modifier,
) {
    val photo =
        when (snapshot.layout.style) {
            WatermarkStyle.CONSTRUCTION -> Art.site_preview
            WatermarkStyle.ATTENDANCE -> Art.scene_2
            WatermarkStyle.INSPECTION -> Art.scene_3
            WatermarkStyle.WORK_LOG -> Art.scene_1
            WatermarkStyle.PROPERTY -> Art.scene_4
            WatermarkStyle.SAFETY -> Art.scene_0
            WatermarkStyle.TRAVEL -> Art.scene_5
            WatermarkStyle.DELIVERY -> Art.scene_6
            WatermarkStyle.MINIMAL -> Art.scene_7
        }
    Box(modifier) {
        Image(
            painterResource(photo),
            null,
            Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        if (snapshot.visible && snapshot.rows.isNotEmpty())
            Canvas(Modifier.matchParentSize()) {
                val measured = renderer.measure(1080, 1440, snapshot)
                val pad = size.minDimension * .065f
                val scale =
                    min(
                        size.width * .71f / measured.bounds.width(),
                        size.height * .72f / measured.bounds.height(),
                    )
                drawIntoCanvas { wrapped ->
                    val canvas = wrapped.nativeCanvas
                    canvas.save()
                    canvas.translate(pad, size.height - pad - measured.bounds.height() * scale)
                    canvas.scale(scale, scale)
                    canvas.translate(-measured.bounds.left, -measured.bounds.top)
                    renderer.draw(canvas, 1080, 1440, snapshot)
                    canvas.restore()
                }
            }
    }
}
