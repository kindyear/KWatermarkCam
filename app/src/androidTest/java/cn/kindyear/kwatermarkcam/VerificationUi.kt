package cn.kindyear.kwatermarkcam

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue

/** Normal accessible app interactions; never accepts system security/permission dialogs. */
object VerificationUi {
    fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && node.isEnabled && predicate(node)) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        val deadline = SystemClock.elapsedRealtime() + 10000
        while (SystemClock.elapsedRealtime() < deadline) {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            // Re-read virtual Compose children after gestures and animated page replacement.
            if (android.os.Build.VERSION.SDK_INT >= 37) automation.clearCache()
            val root = automation.rootInActiveWindow
            check(root == null || root.packageName?.toString() == "cn.kindyear.kwatermarkcam.verification") {
                "Unexpected external/system window; manual security confirmation is not automated"
            }
            visit(root)?.let { return it }
            Thread.sleep(100)
        }
        error("App accessibility element was not found")
    }
    fun clickText(text: String) {
        val deadline = SystemClock.elapsedRealtime() + 10000
        while (SystemClock.elapsedRealtime() < deadline) {
            var node = find { candidate ->
                if (candidate.text?.toString() != text && candidate.contentDescription?.toString() != text) false
                else {
                    var target = candidate
                    while (!target.isClickable && target.parent != null) target = target.parent
                    target.isClickable && target.isEnabled
                }
            }
            while (!node.isClickable && node.parent != null) node = node.parent
            if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            // The composition may have replaced this node; re-read the tree on stale dispatch.
            Thread.sleep(100)
        }
        error("Clickable app element did not accept action: $text")
    }
    fun enterSearch(value: String) {
        val node = find { it.className?.toString() == "android.widget.EditText" }
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
    }
}
