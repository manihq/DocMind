package com.manihq.docmind.domain.vector

import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlin.math.ln

/** Some models embed queries and documents differently (asymmetric retrieval). */
enum class EmbeddingTask { DOCUMENT, QUERY }

/**
 * Generates embeddings. Implementations: [HashingEmbeddingProvider] (on-device), a backend provider and a
 * development-only Gemini provider. Callers should use [EmbeddingService], which adds batching and validation.
 */
interface EmbeddingProvider {
    /** Stable id stored with each vector; vectors from different models are never compared. */
    val modelId: String
    val label: String
    val maxBatchSize: Int
    val isRemote: Boolean
    suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>>

    /**
     * The model id that new vectors would be stored under right now, or null if it can't be determined (e.g. a
     * remote service is unreachable). Fixed for most providers; a backend can change its model at any time.
     */
    suspend fun currentModelId(): String? = modelId
}

/** Batching + normalisation + validation around any [EmbeddingProvider]. */
class EmbeddingService(private val provider: EmbeddingProvider) {
    val modelId: String get() = provider.modelId
    val isRemote: Boolean get() = provider.isRemote
    val label: String get() = provider.label

    suspend fun embed(texts: List<String>, task: EmbeddingTask, onBatch: suspend (done: Int, total: Int) -> Unit = { _, _ -> }): Outcome<List<FloatArray>> {
        if (texts.isEmpty()) return Outcome.Success(emptyList())
        val result = ArrayList<FloatArray>(texts.size)
        for (batch in texts.chunked(provider.maxBatchSize.coerceAtLeast(1))) {
            val vectors = when (val r = provider.embed(batch, task)) {
                is Outcome.Failure -> return r
                is Outcome.Success -> r.value
            }
            if (vectors.size != batch.size) return Outcome.Failure(DocError.Ai("The embedding service returned ${vectors.size} vectors for ${batch.size} texts."))
            val dims = (result.firstOrNull() ?: vectors.first()).size
            for (v in vectors) {
                if (v.size != dims) return Outcome.Failure(DocError.Ai("Inconsistent embedding dimensions."))
                val normalized = runCatching { VectorMath.normalize(v) }.getOrElse {
                    return Outcome.Failure(DocError.Ai("The embedding service returned an invalid vector."))
                }
                result += normalized
            }
            onBatch(result.size, texts.size)
        }
        return Outcome.Success(result)
    }

    suspend fun embedQuery(text: String): Outcome<FloatArray> = embed(listOf(text), EmbeddingTask.QUERY).map { it.single() }
}

/**
 * On-device lexical embedding using feature hashing ("hashing trick"): lower-cased word unigrams and bigrams, minus
 * stop words, are hashed into a fixed number of signed buckets with sub-linear term frequency, then L2-normalised.
 *
 * It needs no network or model download and is deterministic, so offline semantic search and tests always work.
 * It captures shared vocabulary and phrases, not deep meaning (synonyms won't match); remote neural embeddings are
 * used when the user enables an AI provider.
 */
class HashingEmbeddingProvider(private val dimensions: Int = 512) : EmbeddingProvider {
    override val modelId = "docmind-hashing-v1-$dimensions"
    override val label = "On-device lexical embeddings"
    override val maxBatchSize = 256
    override val isRemote = false

    override suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>> = Outcome.Success(texts.map { vectorize(it) })

    fun vectorize(text: String): FloatArray {
        val tokens = tokenize(text)
        val counts = HashMap<String, Int>()
        tokens.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        tokens.zipWithNext { a, b -> "$a $b" }.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        val vector = FloatArray(dimensions)
        for ((feature, count) in counts) {
            val h = fnv1a(feature)
            val index = ((h ushr 1) % dimensions).toInt()
            val sign = if (h and 1L == 0L) 1f else -1f
            val weight = (1.0 + ln(count.toDouble())).toFloat() * if (' ' in feature) BIGRAM_WEIGHT else 1f
            vector[index] += sign * weight
        }
        // Empty or stop-word-only text: a tiny constant vector keeps the result valid (it matches nothing strongly).
        if (counts.isEmpty()) vector[0] = 1e-3f
        return VectorMath.normalize(vector)
    }

    companion object {
        private const val BIGRAM_WEIGHT = 0.5f
        private val wordRegex = Regex("[\\p{L}\\p{N}]+")
        private val stopWords = setOf(
            "a", "an", "the", "and", "or", "but", "of", "to", "in", "on", "at", "for", "with", "by", "from", "as", "is", "are", "was",
            "were", "be", "been", "being", "it", "its", "this", "that", "these", "those", "what", "which", "who", "whom", "how", "do",
            "does", "did", "can", "could", "should", "would", "will", "about", "into", "than", "then", "there", "their", "they", "them",
            "i", "you", "we", "he", "she", "my", "your", "our", "me", "us", "not", "no", "so", "if", "also", "any", "all", "such",
        )

        fun tokenize(text: String): List<String> =
            wordRegex.findAll(text.lowercase()).map { stem(it.value) }.filter { it.length > 1 && it !in stopWords }.toList()

        /** Very light plural stemming so "embeddings" matches "embedding". */
        private fun stem(word: String): String = when {
            word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
            word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
            else -> word
        }

        /** 64-bit FNV-1a: stable across runs and platforms (unlike String.hashCode semantics guarantees). */
        fun fnv1a(s: String): Long {
            var hash = -0x340d631b7bdddcdbL
            for (c in s) {
                hash = hash xor c.code.toLong()
                hash *= 0x100000001b3L
            }
            return hash
        }
    }
}
