package cn.kindyear.kwatermarkcam.core.enterprise

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.graphics.PathParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.json.JSONTokener

/** Only executes the pinned, downloaded SDK. Templates are data, never executable HTML/JS. */
@Singleton
class EnterpriseRenderer
@Inject
constructor(@param:ApplicationContext private val context: Context) {
    private var web: WebView? = null
    private val mutex = Mutex()

    private suspend fun evaluate(script: String): String =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                requireNotNull(web).evaluateJavascript(script) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            }
        }

    private suspend fun ready() {
        if (web != null) return
        val root = File(context.filesDir, "enterprise/assets")
        val approved =
            withContext(Dispatchers.IO) {
                val root = File(context.filesDir, "enterprise/assets")
                val manifest =
                    JSONObject(
                        context.assets.open("enterprise-sdk/manifest.json").bufferedReader().use {
                            it.readText()
                        }
                    )
                val approved =
                    objects(manifest.getJSONArray("assets")).associateBy { it.getString("name") }
                for ((name, entry) in approved) {
                    val file = File(root, name)
                    check(file.exists() && sha256(file) == entry.getString("sha256")) {
                        "企业绘制资源缺失或校验失败，请联网重新同步"
                    }
                }
                approved
            }
        withContext(Dispatchers.Main.immediate) {
            web =
                WebView(context).apply {
                    webChromeClient =
                        object : WebChromeClient() {
                            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                                Log.w("EnterpriseRenderer", message.message())
                                return true
                            }
                        }
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    webViewClient =
                        object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                Log.d("EnterpriseRenderer", "Local engine page loaded")
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ) =
                                request.url.host != "renderer.kwc.invalid" ||
                                    request.url.path != "/index.html"

                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest,
                            ): WebResourceResponse {
                                val name = request.url.path.orEmpty().removePrefix("/")
                                if (
                                    request.url.host == "renderer.kwc.invalid" &&
                                        name == "index.html"
                                )
                                    return WebResourceResponse(
                                        "text/html",
                                        "UTF-8",
                                        ByteArrayInputStream(
                                            """<!doctype html><meta charset="utf-8"><script src="/engine.js"></script><script>window.kwcReady=false;Promise.all([fetch('/NotoSansCJKsc-Regular.otf').then(r=>r.arrayBuffer()),fetch('/NotoSansCJKsc-Bold.otf').then(r=>r.arrayBuffer())]).then(v=>{KWCEngine.loadFonts(new Uint8Array(v[0]),new Uint8Array(v[1]));window.kwcReady=true}).catch(e=>window.kwcError=String(e));</script>"""
                                                .toByteArray()
                                        ),
                                    )
                                val entry = approved[name]
                                if (request.url.host != "renderer.kwc.invalid" || entry == null)
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        403,
                                        "Forbidden",
                                        emptyMap(),
                                        ByteArrayInputStream(ByteArray(0)),
                                    )
                                return WebResourceResponse(
                                    entry.getString("mime"),
                                    null,
                                    File(root, name).inputStream(),
                                )
                            }
                        }
                    loadUrl("https://renderer.kwc.invalid/index.html")
                }
        }
        withTimeout(45000) {
            while (evaluate("window.kwcReady===true") != "true") {
                val error = evaluate("window.kwcError||null")
                check(error == "null") { "企业绘制引擎加载失败：$error" }
                delay(80)
            }
        }
    }

    suspend fun compile(
        document: JSONObject,
        renderContext: JSONObject,
        width: Int,
        height: Int,
    ): EnterpriseScene = mutex.withLock {
        try {
            ready()
            val request =
                "JSON.stringify((function(){try{return KWCEngine.compile(JSON.parse(${JSONObject.quote(document.toString())}),JSON.parse(${JSONObject.quote(renderContext.toString())}),$width,$height)}catch(e){return {error:String(e)}}})())"
            val result = withTimeout(15000) { evaluate(request) }
            val text = JSONTokener(result).nextValue() as? String ?: error("企业绘制结果为空")
            require(text.length < 4 * 1024 * 1024) { "企业水印图形过大" }
            val data = JSONObject(text)
            check(!data.has("error")) { data.optString("error") }
            require(data.getString("engineVersion") == "kwc-vector-1.1.0")
            withContext(Dispatchers.Default) {
                data.put("logo", document.optJSONObject("logo"))
                EnterpriseScene(data)
            }
        } catch (e: Exception) {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                web?.destroy()
                web = null
            }
            throw e
        }
    }
}

class EnterpriseScene(val data: JSONObject) {
    private val logo = EnterpriseLogo.parse(data.optJSONObject("logo"))
    private data class Item(
        val kind: String,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val radius: Float,
        val color: Int,
        val path: Path?,
        val shadow: Boolean,
    )

    val width = data.getInt("width")
    val height = data.getInt("height")
    private val items =
        objects(data.getJSONArray("items"))
            .also { require(it.size <= 5000) }
            .map { item ->
                val color = item.getString("fill")
                require(color.matches(Regex("#[a-fA-F0-9]{8}")))
                val argb =
                    Color.argb(
                        color.substring(7, 9).toInt(16),
                        color.substring(1, 3).toInt(16),
                        color.substring(3, 5).toInt(16),
                        color.substring(5, 7).toInt(16),
                    )
                val kind = item.getString("kind")
                require(kind in setOf("rect", "circle", "path"))
                val path =
                    if (kind == "path") {
                        val d = item.getString("d")
                        require(d.length < 200000)
                        requireNotNull(PathParser.createPathFromPathData(d)).apply {
                            val m =
                                Matrix().apply {
                                    setScale(
                                        item.getDouble("sx").toFloat(),
                                        item.getDouble("sy").toFloat(),
                                    )
                                    postTranslate(
                                        item.getDouble("x").toFloat(),
                                        item.getDouble("y").toFloat(),
                                    )
                                }
                            transform(m)
                        }
                    } else null
                Item(
                    kind,
                    item.optDouble("x").toFloat(),
                    item.optDouble("y").toFloat(),
                    item.optDouble("width", 0.0).toFloat(),
                    item.optDouble("height", 0.0).toFloat(),
                    item.optDouble("radius", 0.0).toFloat(),
                    argb,
                    path,
                    item.optBoolean("shadow", false),
                )
            }

    fun draw(canvas: Canvas, outputWidth: Int, outputHeight: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.save()
        canvas.scale(outputWidth.toFloat() / width, outputHeight.toFloat() / height)
        for (item in items) {
            paint.color = item.color
            if (item.shadow)
                paint.setShadowLayer(
                    4f * minOf(width, height) / 1080,
                    0f,
                    2f * minOf(width, height) / 1080,
                    Color.argb(210, 0, 0, 0),
                )
            else paint.clearShadowLayer()
            when (item.kind) {
                "rect" ->
                    canvas.drawRoundRect(
                        RectF(item.x, item.y, item.x + item.width, item.y + item.height),
                        item.radius,
                        item.radius,
                        paint,
                    )
                "circle" -> canvas.drawCircle(item.x, item.y, item.radius, paint)
                "path" -> canvas.drawPath(requireNotNull(item.path), paint)
            }
        }
        logo?.draw(canvas, width, height)
        canvas.restore()
    }
}
