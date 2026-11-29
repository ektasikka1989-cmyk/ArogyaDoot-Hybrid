package com.example.arfas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Optional original-PDF cache. Uses only user-approved HTTPS downloads; no schema or KB changes. */
object SopNavPdfCache {
    private fun key(url: String): String = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun cacheFile(context: Context, url: String): File =
        File(File(context.filesDir, "asha_sop_offline_pdfs"), "${key(url)}.pdf")

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private fun validSha(value: String): String = value.lowercase()
        .takeIf { it.matches(Regex("[0-9a-f]{64}")) }.orEmpty()

    /** On-disk cache is checked against the catalog SHA where available. No cached PDFs are deleted. */
    suspend fun validatedCached(context: Context, url: String, catalogSha256: String = ""): File? =
        withContext(Dispatchers.IO) {
            val file = url.takeIf { it.startsWith("https://") }?.let { cacheFile(context, it) }
                ?.takeIf { it.isFile && it.length() in 8L..(75L * 1024 * 1024) }
                ?: return@withContext null
            val header = ByteArray(5)
            if (file.inputStream().use { it.read(header) } != 5 || header.toString(Charsets.US_ASCII) != "%PDF-")
                return@withContext null
            val expected = validSha(catalogSha256)
            if (expected.isNotBlank() && sha256(file) != expected) return@withContext null
            file
        }

    private fun sha256(file: File): String {
        val digester = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                digester.update(buffer, 0, n)
            }
        }
        return hex(digester.digest())
    }

    /** The worker explicitly requests a PDF download; reject a catalog-hash mismatch. */
    /** A link to a PDF on an HTML landing page: the one with the same file name as [original] first, else the only .pdf link. */
    internal fun pdfLinkIn(html: String, base: URL, original: String): String? {
        val links = Regex("(?i)(?:href|src)\\s*=\\s*[\"']([^\"'#]+?\\.pdf(?:\\?[^\"'#]*)?)[\"']").findAll(html)
            .mapNotNull { m -> runCatching { URL(base, m.groupValues[1].replace("&amp;", "&")).toString() }.getOrNull() }
            .filter { it.startsWith("https://") }.distinct().toList()
        val name = original.substringBefore('#').substringBefore('?').substringAfterLast('/').lowercase()
        return links.firstOrNull { it.substringBefore('?').substringAfterLast('/').lowercase() == name } ?: links.singleOrNull()
    }

    /** The website answered with a web page (a sign-in, consent or bot check) instead of the PDF: the app's browser view gets it. */
    class WebPageNotPdf(message: String) : Exception(message)

    suspend fun download(context: Context, url: String, catalogSha256: String = ""): File = downloadDetailed(context, url, catalogSha256).first

    /**
     * 28 Nov 2026 (owner: "the download PDF is not working, I have to attach it manually"): government sites replace a PDF
     * at the same address. A newer edition no longer matches the indexed SHA-256; it used to be refused. Now it is kept as
     * the "other copy" (exactly like a copy the worker attaches) and opened with a note that the page may differ.
     * Returns the file and whether it is the exact indexed version.
     */
    suspend fun downloadDetailed(context: Context, url: String, catalogSha256: String = "", cookie: String? = null,
                                 userAgent: String? = null, triedLink: Boolean = false): Pair<File, Boolean> = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Only secure HTTPS source links can be downloaded." }
        validatedCached(context, url, catalogSha256)?.let { return@withContext it to true }
        val target = cacheFile(context, url)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        val connection = URL(url.substringBefore('#')).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 40_000
        connection.instanceFollowRedirects = true
        // 24 Nov 2026 (project owner: the PDF opened in a browser but not from the app): some government sites refuse
        // requests that do not look like a browser. Ask the way a phone browser does.
        connection.setRequestProperty("User-Agent", userAgent ?: "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
        // 28 Nov 2026: a download started from the app's own browser view carries that view's cookies (consent / bot check passed).
        if (!cookie.isNullOrBlank()) connection.setRequestProperty("Cookie", cookie)
        connection.setRequestProperty("Accept", "application/pdf,application/octet-stream;q=0.9,*/*;q=0.8")
        connection.setRequestProperty("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
        try {
            connection.connect()
            require(connection.url.protocol.equals("https", true)) { "Insecure redirect blocked." }
            require(connection.responseCode in 200..299) { "Document server returned ${connection.responseCode}." }
            require(connection.contentLengthLong <= 75L * 1024 * 1024 || connection.contentLengthLong < 0) { "PDF exceeds cache size limit." }
            var bytes = 0L
            connection.inputStream.use { src -> tmp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = src.read(buffer)
                    if (n < 0) break
                    bytes += n
                    require(bytes <= 75L * 1024 * 1024) { "PDF exceeds cache size limit." }
                    out.write(buffer, 0, n)
                }
            } }
            require(tmp.length() >= 8) { "Downloaded file is empty." }
            val magic = ByteArray(5)
            tmp.inputStream().use { require(it.read(magic) == 5) }
            if (magic.toString(Charsets.US_ASCII) != "%PDF-") {
                // 28 Nov 2026 (owner: the PDF must open inside the app): a landing page often links the real PDF. Follow
                // one link to a .pdf on that page (same file name first); otherwise the app's browser view is used.
                val link = if (triedLink || tmp.length() > 2_000_000) null else pdfLinkIn(tmp.readText(Charsets.ISO_8859_1), connection.url, url)
                if (link != null) {
                    tmp.delete(); connection.disconnect()
                    return@withContext downloadDetailed(context, link, catalogSha256, cookie, userAgent, triedLink = true).let { (f, exact) ->
                        val dest = if (exact) target else File(target.parentFile, key(url) + ".other.pdf")
                        if (f != dest) { f.copyTo(dest, overwrite = true) }
                        dest to exact
                    }
                }
                throw WebPageNotPdf("The website sent a web page, not the PDF.")
            }
            val expected = validSha(catalogSha256)
            val exact = expected.isBlank() || sha256(tmp) == expected
            val dest = if (exact) target else File(target.parentFile, key(url) + ".other.pdf")
            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
            dest to exact
        } finally { connection.disconnect(); if (tmp.exists()) tmp.delete() }
    }

    /**
     * 24 Nov 2026 (project owner: the PDF did not open on the phone or in the browser): a copy of the original PDF the
     * worker already has on the phone (Downloads, WhatsApp, a USB copy). A copy matching the indexed SHA-256 is kept
     * as the cached original; any other PDF is shown for this time only and labelled (its pages may differ).
     * Returns the file and whether it is the exact indexed version.
     */
    suspend fun importLocal(context: Context, url: String, uri: android.net.Uri, catalogSha256: String = ""): Pair<File, Boolean> =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "asha_sop_offline_pdfs").apply { mkdirs() }
            val tmp = File(dir, key(url) + ".import")
            context.contentResolver.openInputStream(uri)?.use { src -> tmp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024); var bytes = 0L
                while (true) { val n = src.read(buffer); if (n < 0) break; bytes += n
                    require(bytes <= 75L * 1024 * 1024) { "PDF exceeds cache size limit." }; out.write(buffer, 0, n) }
            } } ?: error("Could not open this file.")
            val magic = ByteArray(5)
            require(tmp.length() >= 8 && tmp.inputStream().use { it.read(magic) } == 5 && magic.toString(Charsets.US_ASCII) == "%PDF-") {
                tmp.delete(); "This file is not a PDF." }
            val expected = validSha(catalogSha256)
            val exact = expected.isBlank() || sha256(tmp) == expected
            val target = if (exact && url.startsWith("https://")) cacheFile(context, url) else File(dir, key(url) + ".other.pdf")
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
            target to (exact && expected.isNotBlank())
        }

    /** Like [importLocal], for a PDF already saved by the app (a download from the website's own page). */
    suspend fun importFile(context: Context, url: String, file: File, catalogSha256: String = ""): Pair<File, Boolean> =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "asha_sop_offline_pdfs").apply { mkdirs() }
            val expected = validSha(catalogSha256)
            val exact = expected.isBlank() || sha256(file) == expected
            val target = if (exact && url.startsWith("https://")) cacheFile(context, url) else File(dir, key(url) + ".other.pdf")
            if (file.absolutePath != target.absolutePath) file.copyTo(target, overwrite = true)
            target to (exact && expected.isNotBlank())
        }

    /** A copy the worker added from the phone that is a different edition (see [importLocal]); null when none. */
    suspend fun otherCopy(context: Context, url: String): File? = withContext(Dispatchers.IO) {
        File(File(context.filesDir, "asha_sop_offline_pdfs"), key(url) + ".other.pdf").takeIf { it.isFile && it.length() >= 8 }
    }

    /** Explicit worker-confirmed KB-to-PDF page association, local to this device and PDF identity. */
    fun confirmedPage(context: Context, url: String, sourceSha: String, kbPage: Int?): Int? {
        if (url.isBlank() || kbPage == null) return null
        val ix = context.getSharedPreferences("asha_sop_pdf_page_map", Context.MODE_PRIVATE)
            .getInt(key(url + "|" + sourceSha + "|" + kbPage), -1)
        return ix.takeIf { it >= 0 }
    }

    fun confirmPage(context: Context, url: String, sourceSha: String, kbPage: Int?, physicalIndex: Int) {
        if (url.isBlank() || kbPage == null || physicalIndex < 0) return
        context.getSharedPreferences("asha_sop_pdf_page_map", Context.MODE_PRIVATE).edit()
            .putInt(key(url + "|" + sourceSha + "|" + kbPage), physicalIndex).apply()
    }

    /** Physical PDF pages use zero-based indices. KB-to-PDF offset is NOT assumed verified. */
    suspend fun render(file: File, physicalPageIndex: Int): Pair<Bitmap, Int> = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount > 0) { "No readable PDF pages." }
                val ix = physicalPageIndex.coerceIn(0, renderer.pageCount - 1)
                renderer.openPage(ix).use { page ->
                    val scale = minOf(2f, 1800f / maxOf(page.width, page.height).coerceAtLeast(1))
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap to renderer.pageCount
                }
            }
        }
    }
}
