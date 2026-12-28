package io.nightshore.widgets.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One thing to do. [doneAt] is when it was ticked off, or 0. */
class Task(val id: Long, val text: String, val doneAt: Long = 0L) {
    val done: Boolean get() = doneAt != 0L
}

/** The to-do list: one small file on this phone, which nothing else ever reads or sends. */
object TodoRepo {
    private const val MAX = 200
    const val LONGEST = 300
    @Volatile private var cached: List<Task>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "todo.json")

    /** In the order they are shown: what is left to do as it was arranged, then what is done, latest first. */
    fun load(ctx: Context): List<Task> = cached ?: synchronized(this) {
        cached ?: runCatching {
            val f = file(ctx)
            if (!f.exists()) return@runCatching emptyList()
            val a = JSONArray(f.readText())
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Task(it.getLong("i"), it.getString("t"), it.optLong("d")) } }
        }.onFailure {
            // Never overwritten by the next change: a list that can't be read may still be worth rescuing.
            Log.w(TAG, "unreadable to-do list: $it")
            runCatching { file(ctx).renameTo(File(ctx.filesDir, "todo.unreadable-${System.currentTimeMillis()}.json")) }
        }.getOrDefault(emptyList()).also { cached = it }
    }

    private fun change(ctx: Context, how: (List<Task>) -> List<Task>): List<Task> = synchronized(this) {
        val (left, done) = how(load(ctx)).partition { !it.done }
        val list = left + done.sortedByDescending { it.doneAt }
        val a = JSONArray()
        for (t in list) a.put(JSONObject().put("i", t.id).put("t", t.text).put("d", t.doneAt))
        val tmp = File(ctx.filesDir, "todo.json.tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(file(ctx))) error("could not store the to-do list")
        list.also { cached = it }
    }

    /** One task for each line, on top of the list in the order given. Bullets and boxes in front of pasted lines are dropped. */
    fun add(ctx: Context, text: String): List<Task> = change(ctx) { old ->
        val next = (old.maxOfOrNull { it.id } ?: 0L) + 1
        val lines = text.lines().map { it.trim().replace(Regex("^(?:[-*\u2022]|\\[[ xX]?])\\s+"), "").replace(Regex("^\\[[ xX]?]\\s+"), "").take(LONGEST).trim() }.filter { it.isNotEmpty() }
        (lines.mapIndexed { i, t -> Task(next + i, t) } + old).take(MAX)
    }

    fun toggle(ctx: Context, id: Long): List<Task> = change(ctx) { old ->
        val t = old.firstOrNull { it.id == id } ?: return@change old
        // Taken back, it goes to the top, where it is seen.
        if (t.done) listOf(Task(t.id, t.text)) + old.filter { it.id != id } else old.map { if (it.id == id) Task(it.id, it.text, System.currentTimeMillis()) else it }
    }

    fun edit(ctx: Context, id: Long, text: String): List<Task> = change(ctx) { old ->
        val clean = text.replace('\n', ' ').trim().take(LONGEST)
        if (clean.isEmpty()) old.filter { it.id != id } else old.map { if (it.id == id) Task(it.id, clean, it.doneAt) else it }
    }

    fun toTop(ctx: Context, id: Long): List<Task> = change(ctx) { old -> old.filter { it.id == id } + old.filter { it.id != id } }
    fun remove(ctx: Context, ids: Set<Long>): List<Task> = change(ctx) { old -> old.filter { it.id !in ids } }

    /** Puts back what was just removed, in its old place as far as that still exists. */
    fun restore(ctx: Context, before: List<Task>): List<Task> = change(ctx) { now -> before + now.filter { n -> before.none { it.id == n.id } } }

    /** As text, one line each, which [add] reads back. */
    fun asText(list: List<Task>): String = list.filter { !it.done }.joinToString("\n") { "- ${it.text}" }

    fun demo(): List<Task> = listOf(Task(1, "Book the dentist"), Task(2, "Call the landlord about the heating"), Task(3, "Renew passport"), Task(4, "Buy a birthday card"), Task(5, "Water the plants", 1L))
}
