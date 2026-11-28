package com.example.arfas

import android.content.Context
import java.io.File

/** Phone storage for [SopNotebook]: one append-only text file in the app's private folder. */
object SopNotebookStore {
    private const val FILE = "sop_notebook.jsonl"
    private val lock = Any()
    private fun file(c: Context) = File(c.filesDir, FILE)

    /** Records an answered question; returns its id (0 when nothing was recorded). */
    fun record(c: Context, r: SopNavResults, clean: (String) -> String): Long {
        if (r.answer.isBlank()) return 0L
        return synchronized(lock) {
            runCatching {
                val f = file(c); val id = maxOf(System.currentTimeMillis(), (f.takeIf { it.exists() }?.readLines()?.let { SopNotebook.parse(it).firstOrNull()?.id } ?: 0L) + 1)
                val all = SopNotebook.trim((if (f.exists()) f.readLines() else emptyList()) + SopNotebook.answerLine(id, r, clean))
                f.writeText(all.joinToString("\n", postfix = "\n")); id
            }.getOrDefault(0L)
        }
    }

    fun recordSection(c: Context, id: Long, kind: String, lines: String, by: String, clean: (String) -> String) {
        if (id <= 0) return
        synchronized(lock) { runCatching { file(c).appendText(SopNotebook.sectionLine(id, kind, lines, by, clean) + "\n") } }
    }

    fun recordRating(c: Context, id: Long, up: Boolean, note: String, clean: (String) -> String) {
        if (id <= 0) return
        synchronized(lock) { runCatching { file(c).appendText(SopNotebook.ratingLine(id, up, note, clean) + "\n") } }
    }

    fun list(c: Context): List<SopNotebook.Entry> = synchronized(lock) { runCatching { SopNotebook.parse(file(c).readLines()) }.getOrDefault(emptyList()) }
    fun clear(c: Context) { synchronized(lock) { runCatching { file(c).delete() } } }
}
