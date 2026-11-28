/*
Vendored/adapted from OnDeviceRAG_Android core/vectorsearch/VectorIndex.kt and model types.
https://github.com/muhammedelsami/OnDeviceRAG_Android
MIT License

Copyright (c) 2026 Muhammed Elşami

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

*/
package com.example.arfas

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

/**
 * Brute-force cosine search over every stored chunk.
 *
 * All vectors sit in one flat row-major `FloatArray` (`count * dimension`) so a query is a
 * single pass of multiply-adds with no per-chunk allocation. Vectors are L2-normalized, so the
 * dot product *is* the cosine similarity. At thousands of chunks this takes a few milliseconds;
 * an ANN index would only pay off at hundreds of thousands.
 *
 * Thread safety: [rebuild] assembles a fresh immutable [Snapshot] and swaps a single reference,
 * so a concurrent [search] always sees either the old or the new index, never a half-built one.
 */
internal class SopUpstreamVectorIndex
    constructor(
        private val defaultDispatcher: CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    ) {
        private class ChunkRef(val chunkId: Long, val text: String, val pageIndex: Int, val documentTitle: String)

        private class Snapshot(
            val dimension: Int,
            val matrix: FloatArray,
            val refs: List<ChunkRef>,
            val staleCount: Int,
        ) {
            val count: Int get() = refs.size

            fun stats() = SopUpstreamIndexStats(count = count, dimension = dimension, staleCount = staleCount)
        }

        @Volatile
        private var snapshot = Snapshot(dimension = 0, matrix = FloatArray(0), refs = emptyList(), staleCount = 0)

        private val _stats = MutableStateFlow(SopUpstreamIndexStats())
        val stats: StateFlow<SopUpstreamIndexStats> = _stats.asStateFlow()

        /**
         * Replaces the whole index.
         *
         * @param activeModel identifier of the embedder in use. Chunks produced by any other model are
         * counted as stale and skipped: their vectors live in a different space, and comparing them
         * would return confident nonsense even when dimensions coincide. Rows whose vector length does
         * not match the first usable row are skipped as corrupt.
         */
        suspend fun rebuild(chunks: List<SopUpstreamIndexedChunk>, activeModel: String) = withContext(defaultDispatcher) {
            val usable = chunks.filter { it.embeddingModel == activeModel }
            val stale = chunks.size - usable.size
            val dimension = usable.firstOrNull { it.vector.isNotEmpty() }?.vector?.size ?: 0

            val refs = ArrayList<ChunkRef>(usable.size)
            val matrix = FloatArray(usable.size * dimension)
            var row = 0
            for (chunk in usable) {
                if (chunk.vector.size != dimension || dimension == 0 || !validUnitVector(chunk.vector)) continue
                System.arraycopy(chunk.vector, 0, matrix, row * dimension, dimension)
                refs += ChunkRef(chunk.chunkId, chunk.text, chunk.pageIndex, chunk.documentTitle)
                row++
            }
            val trimmed = if (row == usable.size) matrix else matrix.copyOf(row * dimension)

            val next = Snapshot(dimension, trimmed, refs, stale)
            snapshot = next
            _stats.value = next.stats()
        }

        /** Cosine of [query] with the stored vector of [chunkId] (a lexical hit that E5 did not rank), or null. */
        fun similarity(query: FloatArray, chunkId: Long): Float? {
            val index = snapshot
            if (index.count == 0 || query.size != index.dimension) return null
            val row = index.refs.indexOfFirst { it.chunkId == chunkId }.takeIf { it >= 0 } ?: return null
            var sum = 0f
            val offset = row * index.dimension
            for (i in 0 until index.dimension) sum += index.matrix[offset + i] * query[i]
            return sum
        }

        fun clear() {
            val next = Snapshot(dimension = 0, matrix = FloatArray(0), refs = emptyList(), staleCount = 0)
            snapshot = next
            _stats.value = next.stats()
        }

        /**
         * @param minimumScore inclusive cosine threshold. Callers pass a tiny value (see
         * `RagPipeline`) because mean-pooled embeddings are anisotropic and an absolute cutoff cannot
         * separate relevant from irrelevant; it only removes exact zeros from the lexical fallback.
         */
        suspend fun search(query: FloatArray, topK: Int = 5, minimumScore: Float = 0f): List<SopUpstreamSearchHit> =
            withContext(defaultDispatcher) {
                val index = snapshot
                if (index.count == 0 || query.size != index.dimension || topK <= 0 || !validUnitVector(query)) return@withContext emptyList()

                val dimension = index.dimension
                val matrix = index.matrix
                val scores = FloatArray(index.count)
                for (row in 0 until index.count) {
                    if (row % 128 == 0) kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val offset = row * dimension
                    var sum = 0f
                    for (i in 0 until dimension) sum += matrix[offset + i] * query[i]
                    scores[row] = sum
                }

                scores.indices
                    .filter { scores[it] >= minimumScore }
                    .sortedByDescending { scores[it] }
                    .take(topK)
                    .map { row ->
                        val ref = index.refs[row]
                        SopUpstreamSearchHit(
                            chunkId = ref.chunkId,
                            text = ref.text,
                            pageIndex = ref.pageIndex,
                            documentTitle = ref.documentTitle,
                            score = scores[row],
                        )
                    }
            }
    }

private fun validUnitVector(vector: FloatArray): Boolean {
    if (vector.isEmpty() || vector.any { !it.isFinite() }) return false
    val norm2 = vector.sumOf { it.toDouble() * it.toDouble() }
    return norm2 in 0.98..1.02
}

/** Input row for [SopUpstreamVectorIndex.rebuild]: a stored chunk with its decoded vector. */
internal class SopUpstreamIndexedChunk(
    val chunkId: Long,
    val text: String,
    val pageIndex: Int,
    val documentTitle: String,
    val embeddingModel: String,
    val vector: FloatArray,
)

/**
 * Shape of the in-memory vector index.
 *
 * @property staleCount chunks stored with a different embedding model than the active one; they
 * are not searchable until their document is deleted and re-ingested.
 */
internal data class SopUpstreamIndexStats(
    val count: Int = 0,
    val dimension: Int = 0,
    val staleCount: Int = 0,
)

/** One retrieved chunk together with the information needed to cite it. */
internal data class SopUpstreamSearchHit(
    val chunkId: Long,
    val text: String,
    /** Zero-based page index; shown to the user as `pageIndex + 1`. */
    val pageIndex: Int,
    val documentTitle: String,
    /** Cosine similarity between the query and the chunk vector, in `[-1, 1]`. */
    val score: Float,
)
