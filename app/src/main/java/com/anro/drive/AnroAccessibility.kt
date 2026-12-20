package com.anro.drive

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * স্ক্রিন "দেখা" ও চালানোর জন্য: ক্লিক, স্ক্রল, লেখা, হোম/ব্যাক, স্ক্রিনের লেখা পড়া।
 * ইউজারকে সেটিংস থেকে একবার চালু করতে হয়।
 */
class AnroAccessibility : AccessibilityService() {
    companion object {
        @Volatile var instance: AnroAccessibility? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun global(action: Int): Boolean = performGlobalAction(action)

    fun clickText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(text)
        for (n in nodes) {
            var c: AccessibilityNodeInfo? = n
            while (c != null) {
                if (c.isClickable) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                c = c.parent
            }
        }
        return false
    }

    fun readScreen(): String {
        val root = rootInActiveWindow ?: return "স্ক্রিন পড়তে পারছি না"
        val out = ArrayList<String>()
        collect(root, out, 0)
        return if (out.isEmpty()) "স্ক্রিনে কোনো লেখা পাচ্ছি না"
        else "স্ক্রিনে আছে: " + out.take(20).joinToString(", ")
    }

    private fun collect(n: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (n == null || depth > 25 || out.size >= 40) return
        val s = n.text?.toString() ?: n.contentDescription?.toString()
        if (!s.isNullOrBlank()) out.add(s.take(60))
        for (i in 0 until n.childCount) collect(n.getChild(i), out, depth + 1)
    }

    fun scroll(forward: Boolean): Boolean {
        val node = findScrollable(rootInActiveWindow, 0) ?: return false
        return node.performAction(
            if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        )
    }

    private fun findScrollable(n: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (n == null || depth > 25) return null
        if (n.isScrollable) return n
        for (i in 0 until n.childCount) {
            val r = findScrollable(n.getChild(i), depth + 1)
            if (r != null) return r
        }
        return null
    }

    fun typeText(s: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }
}
