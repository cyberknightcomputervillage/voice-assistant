package com.myassistant.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock

object CommandRouter {
    private fun go(c: Context, i: Intent, say: (String) -> Unit, msg: String) {
        try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); say(msg) } catch (e: Exception) { say("Sorry, I couldn't do that") }
    }
    private fun view(c: Context, url: String, say: (String) -> Unit, msg: String) = go(c, Intent(Intent.ACTION_VIEW, Uri.parse(url)), say, msg)

    /** Finds ANY installed app whose name matches what you said. */
    private fun openApp(c: Context, spoken: String, say: (String) -> Unit) {
        val pm = c.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val s = spoken.lowercase().trim()
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == s }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(s) }
            ?: apps.firstOrNull { s.contains(it.loadLabel(pm).toString().lowercase()) }
        if (hit == null) return say("I couldn't find an app called $spoken")
        val i = pm.getLaunchIntentForPackage(hit.activityInfo.packageName) ?: return say("I can't open that app")
        go(c, i, say, "Opening ${hit.loadLabel(pm)}")
    }

    /** Returns true if the phrase was a phone command; false means "ask the AI". */
    fun handle(c: Context, cmd: String, say: (String) -> Unit): Boolean {
        val a = AssistAccessibilityService.instance
        fun needA11y(): Boolean { if (a == null) say("Please turn on Voice Assistant control in Accessibility settings"); return a == null }
        Regex("^(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$").find(cmd)?.let { openApp(c, it.groupValues[1], say); return true }
        Regex("^play\\s+(.+?)(?:\\s+on youtube)?$").find(cmd)?.let { view(c, "https://www.youtube.com/results?search_query=" + Uri.encode(it.groupValues[1]), say, "Playing ${it.groupValues[1]}"); return true }
        Regex("^(?:navigate|directions?|take me)\\s+(?:to\\s+)?(.+)$").find(cmd)?.let { view(c, "google.navigation:q=" + Uri.encode(it.groupValues[1]), say, "Navigating to ${it.groupValues[1]}"); return true }
        Regex("^(?:search|google|look up)\\s+(?:for\\s+)?(.+)$").find(cmd)?.let { view(c, "https://www.google.com/search?q=" + Uri.encode(it.groupValues[1]), say, "Searching"); return true }
        Regex("^(?:call|dial)\\s+([\\d\\s+]+)$").find(cmd)?.let { go(c, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + it.groupValues[1].replace(" ", ""))), say, "Dialing"); return true }
        Regex("timer.*?(\\d+)\\s*(second|minute|hour)").find(cmd)?.let {
            val m = mapOf("second" to 1, "minute" to 60, "hour" to 3600)[it.groupValues[2]]!!
            go(c, Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, it.groupValues[1].toInt() * m).putExtra(AlarmClock.EXTRA_SKIP_UI, true), say, "Timer set"); return true
        }
        Regex("^(?:click|tap|press)\\s+(?:on\\s+)?(.+)$").find(cmd)?.let { if (!needA11y()) say(if (a!!.clickText(it.groupValues[1])) "Done" else "I can't find ${it.groupValues[1]} on screen"); return true }
        Regex("^type\\s+(.+)$").find(cmd)?.let { if (!needA11y()) say(if (a!!.typeText(it.groupValues[1])) "Typed" else "No text box is selected"); return true }
        if (cmd.startsWith("scroll down")) { if (!needA11y()) { a!!.scroll(true); say("Scrolling") }; return true }
        if (cmd.startsWith("scroll up")) { if (!needA11y()) { a!!.scroll(false); say("Scrolling") }; return true }
        if (cmd == "go back" || cmd == "back") { if (!needA11y()) { a!!.back(); say("Back") }; return true }
        if (cmd == "home" || cmd == "go home") { if (!needA11y()) { a!!.home(); say("Home") }; return true }
        return false
    }

    fun launchApp(c: Context, spoken: String): Boolean {
        val pm = c.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val s = spoken.lowercase().trim()
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == s }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(s) }
            ?: apps.firstOrNull { s.contains(it.loadLabel(pm).toString().lowercase()) }
        val i = hit?.let { pm.getLaunchIntentForPackage(it.activityInfo.packageName) } ?: return false
        return try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }
    }
}
