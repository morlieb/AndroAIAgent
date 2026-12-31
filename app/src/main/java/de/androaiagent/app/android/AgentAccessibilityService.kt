package de.androaiagent.app.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import de.androaiagent.app.core.screen.ScreenNode
import de.androaiagent.app.core.screen.ScreenSnapshot
import de.androaiagent.app.core.screen.ScreenSafety

/**
 * Opt-in AccessibilityService for agent screen control. The user enables it
 * manually in Android Settings; without it, all screen tools report that
 * access is off. A hard denylist (banking / password managers / authenticators)
 * blocks every read and action while such an app is in the foreground.
 *
 * NOTE: BIND_ACCESSIBILITY_SERVICE removes Play-Store eligibility — this is
 * an explicit, opt-in feature for the private sideload build.
 */
class AgentAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AgentAccessibility"
        @Volatile private var instance: AgentAccessibilityService? = null

        fun isEnabled(context: Context): Boolean =
            isServiceEnabled(
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty(),
                context.packageName
            )

        /**
         * Parses Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES (colon-separated
         * `package/class` entries; class may be relative `.android.X` or absolute
         * `package.android.X`). The previous substring check used the relative
         * form only and never matched Android's absolute form.
         */
        fun isServiceEnabled(enabledServices: String, packageName: String): Boolean {
            if (enabledServices.isBlank()) return false
            return enabledServices.split(':').any { entry ->
                val slash = entry.lastIndexOf('/')
                if (slash <= 0) return@any false
                val pkg = entry.substring(0, slash)
                val cls = entry.substring(slash + 1)
                pkg == packageName && (cls == ".android.AgentAccessibilityService" ||
                    cls == "$packageName.android.AgentAccessibilityService" ||
                    cls.endsWith(".AgentAccessibilityService"))
            }
        }

        fun snapshot(): ScreenSnapshot? {
            val svc = instance ?: return null
            val root = svc.rootInActiveWindow ?: return ScreenSnapshot()
            val nodes = mutableListOf<ScreenNode>()
            collect(root, nodes, depth = 0)
            return ScreenSnapshot(
                packageName = root.packageName?.toString().orEmpty(),
                windowTitle = "",
                nodes = nodes
            )
        }

        private fun collect(node: AccessibilityNodeInfo, out: MutableList<ScreenNode>, depth: Int) {
            if (out.size >= 120 || depth > 14 || !node.isVisibleToUser) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0 &&
                (node.text?.isNotBlank() == true || node.contentDescription?.isNotBlank() == true ||
                    node.isClickable || node.isEditable || node.isScrollable)
            ) {
                out += ScreenNode(
                    text = node.text?.toString().orEmpty(),
                    contentDescription = node.contentDescription?.toString().orEmpty(),
                    className = node.className?.toString().orEmpty(),
                    resourceId = node.viewIdResourceName.orEmpty(),
                    x = rect.centerX(), y = rect.centerY(),
                    width = rect.width(), height = rect.height(),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable
                )
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { collect(it, out, depth + 1) }
            }
        }

        fun guardForeground(): Pair<Boolean, String> {
            val snap = snapshot() ?: return false to "Accessibility-Service ist nicht aktiv."
            if (ScreenSafety.isSensitivePackage(snap.packageName)) {
                return false to "Sensible App im Vordergrund (${snap.packageName}) — Bildschirmsteuerung ist dort gesperrt."
            }
            return true to snap.packageName
        }

        fun tapAt(x: Int, y: Int): Pair<Boolean, String> {
            val svc = instance ?: return false to "Accessibility-Service ist nicht aktiv."
            val (ok, pkg) = guardForeground()
            if (!ok) return false to pkg
            val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            val gesture = GestureDescription.Builder().addStroke(
                GestureDescription.StrokeDescription(path, 0, 60)
            ).build()
            return svc.dispatchGesture(gesture, null, null) to
                if (svc.lastDispatchOk) "Tap an ($x, $y) gesendet." else "Tap an ($x, $y) abgelehnt."
        }

        fun tapByText(query: String): Pair<Boolean, String> {
            val svc = instance ?: return false to "Accessibility-Service ist nicht aktiv."
            val (ok, pkg) = guardForeground()
            if (!ok) return false to pkg
            val root = svc.rootInActiveWindow ?: return false to "Kein aktives Fenster."
            val matches = findNodes(root, query)
            if (matches.isEmpty()) return false to "Kein Element mit '$query' gefunden."
            for (node in matches) {
                var target: AccessibilityNodeInfo? = node
                while (target != null && !target.isClickable) {
                    target = target.parent
                }
                if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true to "Element '$query' angeklickt."
                }
            }
            return false to "Element '$query' gefunden, aber nicht anklickbar."
        }

        private fun findNodes(root: AccessibilityNodeInfo, query: String): List<AccessibilityNodeInfo> {
            val q = query.trim().lowercase()
            val out = mutableListOf<AccessibilityNodeInfo>()
            fun walk(node: AccessibilityNodeInfo) {
                val text = node.text?.toString().orEmpty().lowercase()
                val desc = node.contentDescription?.toString().orEmpty().lowercase()
                val id = node.viewIdResourceName.orEmpty().lowercase()
                if (text.contains(q) || desc.contains(q) || id.contains(q)) out += node
                for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it) }
            }
            walk(root)
            return out
        }

        fun typeText(text: String): Pair<Boolean, String> {
            val svc = instance ?: return false to "Accessibility-Service ist nicht aktiv."
            val (ok, pkg) = guardForeground()
            if (!ok) return false to pkg
            val root = svc.rootInActiveWindow ?: return false to "Kein aktives Fenster."
            val editable = findFirstEditable(root) ?: return false to "Kein fokussiertes Eingabefeld gefunden."
            val args = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val setOk = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            return setOk to if (setOk) "Text eingegeben (${text.length} Zeichen)." else "Eingabe fehlgeschlagen."
        }

        private fun findFirstEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isEditable && node.isFocused) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { findFirstEditable(it)?.let { return it } }
            }
            return null
        }

        fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 300): Pair<Boolean, String> {
            val svc = instance ?: return false to "Accessibility-Service ist nicht aktiv."
            val (ok, pkg) = guardForeground()
            if (!ok) return false to pkg
            val path = Path().apply {
                moveTo(x1.toFloat(), y1.toFloat())
                lineTo(x2.toFloat(), y2.toFloat())
            }
            val gesture = GestureDescription.Builder().addStroke(
                GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(50, 2000))
            ).build()
            return svc.dispatchGesture(gesture, null, null) to "Swipe ($x1,$y1) → ($x2,$y2) gesendet."
        }

        fun globalAction(action: Int): Pair<Boolean, String> {
            val svc = instance ?: return false to "Accessibility-Service ist nicht aktiv."
            val (ok, pkg) = guardForeground()
            if (!ok) return false to pkg
            return svc.performGlobalAction(action) to "Globale Aktion ausgeführt."
        }
    }

    @Volatile var lastDispatchOk = true

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "AgentAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Snapshots are taken on demand by tools; no background polling.
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility interrupted")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}
