package com.example.arfas

import android.content.Context
import java.io.File

/**
 * 29 Nov 2026 (project owner): the Ask SOP working notebook of each question answered one problem at a time —
 * the statement, the problems, each problem's pages / answer / status / time, the merged answer and the final result —
 * kept in the app's private storage on this phone (files/sop_work/<start time>.json, newest 100). Registered people's
 * names, phone numbers and e-mails are removed from the text. Never sent anywhere; never used to answer.
 */
internal object SopWorkStore {
    private const val DIR = "sop_work"
    private const val KEEP = 100
    private val lock = Any()

    fun dir(c: Context) = File(c.filesDir, DIR)

    fun save(c: Context, w: SopProblemAnswers.Work, names: Collection<String>) {
        val clean = { t: String -> ArogyaOnlinePolicy.scrubKnownPeople(t, names) }
        val safe = w.copy(statement = clean(w.statement), merged = clean(w.merged), finalAnswer = clean(w.finalAnswer),
            problems = w.problems.map { it.copy(answer = clean(it.answer)) })
        synchronized(lock) {
            runCatching {
                val d = dir(c).apply { mkdirs() }
                File(d, "${w.started}.json").writeText(SopProblemAnswers.toJson(safe).toString(1))
                d.listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
            }
        }
    }

    /** The newest notebook, or null. */
    fun latest(c: Context): String? = synchronized(lock) {
        runCatching { dir(c).listFiles { f -> f.name.endsWith(".json") }?.maxByOrNull { it.name }?.readText() }.getOrNull()
    }
}
