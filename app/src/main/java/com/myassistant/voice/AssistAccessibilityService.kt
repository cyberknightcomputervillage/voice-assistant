package com.myassistant.voice

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AssistAccessibilityService : AccessibilityService() {
    companion object { var instance: AssistAccessibilityService? = null }
    private var nodes: List<AccessibilityNodeInfo> = emptyList()

    override fun onServiceConnected() { instance = this; ListenService.tryStart(this) }
    override fun onUnbind(i: android.content.Intent?): Boolean { instance = null; return super.onUnbind(i) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    /** Describes the current screen as a numbered list the AI can pick from. */
    fun dumpScreen(): String {
        val root = rootInActiveWindow ?: return "(screen not readable)"
        val list = mutableListOf<AccessibilityNodeInfo>()
        val sb = StringBuilder("app: ${root.packageName}\n")
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || list.size >= 70 || d > 25) return
            if (n.isVisibleToUser) {
                val t = if (n.isPassword) "(password field)" else n.text?.toString()?.take(60) ?: ""
                val ds = n.contentDescription?.toString()?.take(60) ?: ""
                if (t.isNotEmpty() || ds.isNotEmpty() || n.isClickable || n.isEditable || n.isScrollable) {
                    sb.append("[${list.size}] ").append(n.className?.toString()?.substringAfterLast('.') ?: "View")
                    if (t.isNotEmpty()) sb.append(" \"$t\"")
                    if (ds.isNotEmpty() && ds != t) sb.append(" desc=\"$ds\"")
                    if (n.isClickable) sb.append(" clickable")
                    if (n.isEditable) sb.append(" editable")
                    if (n.isScrollable) sb.append(" scrollable")
                    sb.append('\n'); list.add(n)
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0); nodes = list
        return sb.toString()
    }

    fun clickNode(id: Int): Boolean {
        val x = nodes.getOrNull(id) ?: return false
        var y: AccessibilityNodeInfo? = x
        while (y != null && !y.isClickable) y = y.parent
        if (y != null && y.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect(); x.getBoundsInScreen(r)
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null)
    }

    fun typeInto(id: Int, t: String): Boolean {
        val n = nodes.getOrNull(id) ?: return typeText(t)
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t) }
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun enter(id: Int): Boolean {
        val n = nodes.getOrNull(id) ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return if (Build.VERSION.SDK_INT >= 30) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) else false
    }

    fun clickText(t: String): Boolean {
        val root = rootInActiveWindow ?: return false
        for (n in root.findAccessibilityNodeInfosByText(t)) {
            var x: AccessibilityNodeInfo? = n
            while (x != null && !x.isClickable) x = x.parent
            if (x != null && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    fun typeText(t: String): Boolean {
        val f = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t) }
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(down: Boolean): Boolean {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.isScrollable) return n
            for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
            return null
        }
        val s = find(rootInActiveWindow) ?: return false
        return s.performAction(if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    }
}
