package com.manihq.docmind.domain.fakes

import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.EmbeddingProvider
import com.manihq.docmind.domain.vector.EmbeddingProviders
import com.manihq.docmind.domain.vector.EmbeddingTask
import com.manihq.docmind.domain.vector.HashingEmbeddingProvider

/** Remote-like provider backed by the deterministic hashing embedder, with switchable failures. */
class FakeRemoteEmbeddings(var fail: Boolean = false, override val maxBatchSize: Int = 3) : EmbeddingProvider {
    private val delegate = HashingEmbeddingProvider(64)
    val batches = mutableListOf<Int>()
    override val modelId = "fake-remote"
    override val label = "Fake remote"
    override val isRemote = true
    override suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>> {
        batches += texts.size
        return if (fail) Outcome.Failure(DocError.Network()) else delegate.embed(texts, task)
    }
}

class FakeProviders(override val local: EmbeddingProvider = HashingEmbeddingProvider(), var remoteProvider: EmbeddingProvider? = null) : EmbeddingProviders {
    override suspend fun remote() = remoteProvider
}
