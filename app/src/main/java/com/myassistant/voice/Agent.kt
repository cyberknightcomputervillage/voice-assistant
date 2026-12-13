package com.myassistant.voice

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** Looks at the screen, asks the AI for the next action, performs it, and repeats until done. */
object Agent {
    private const val SYS = "You control an Android phone to complete the user's task. Each turn you get the task, the steps taken so far, " +
        "and the current screen as numbered elements. Reply with ONLY one JSON object: " +
        "{\"action\": one of open_app, click, type, enter, scroll_down, scroll_up, back, home, wait, done, \"id\": element number for click/type/enter, " +
        "\"text\": text to type, or the app name for open_app, \"say\": a short sentence to say aloud when action is done}. " +
        "Rules: one action per turn. Use open_app to launch apps (do not look for them on the home screen). " +
        "To search or send, type into the field, then click the send/search button or use enter. " +
        "When the task is finished or impossible, use done and say the result in one short sentence. " +
        "NEVER complete payments, purchases, money transfers, or delete data; stop with done and tell the user to finish it themselves. " +
        "If you see a login, password or OTP screen, stop with done and say so."

    fun run(c: Context, p: SharedPreferences, task: String, done: (String) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            var result = "Sorry, I ran out of steps before finishing."
            try {
                val steps = mutableListOf<String>()
                var last = ""; var repeat = 0
                for (n in 1..15) {
                    val svc = AssistAccessibilityService.instance
                    if (svc == null) { result = "Accessibility control was turned off."; break }
                    val prompt = "Task: $task\nSteps so far:\n" + (if (steps.isEmpty()) "none" else steps.joinToString("\n")) +
                        "\n\nCurrent screen:\n" + svc.dumpScreen()
                    val raw = AiClient.complete(p, SYS, prompt)
                    val j = JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1))
                    val act = j.optString("action"); val id = j.optInt("id", -1); val text = j.optString("text")
                    val key = "$act id=$id text=$text"
                    if (key == last) repeat++ else repeat = 0
                    last = key
                    if (repeat >= 2) { result = "I got stuck, sorry."; break }
                    steps += "$n. $key"
                    when (act) {
                        "done" -> { result = j.optString("say", "Done."); break }
                        "open_app" -> if (!CommandRouter.launchApp(c, text)) steps += "(app not found)"
                        "click" -> if (!svc.clickNode(id)) steps += "(click failed)"
                        "type" -> if (!svc.typeInto(id, text)) steps += "(typing failed)"
                        "enter" -> if (!svc.enter(id)) steps += "(enter failed)"
                        "scroll_down" -> svc.scroll(true)
                        "scroll_up" -> svc.scroll(false)
                        "back" -> svc.back()
                        "home" -> svc.home()
                        else -> {}
                    }
                    Thread.sleep(1500)
                }
            } catch (e: Exception) { result = "Something went wrong. ${e.message?.take(60) ?: ""}" }
            main.post { done(result) }
        }.start()
    }
}
