package com.manihq.docmind.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.data.repository.RoomConversationRepository
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.settings.DataStoreSettingsRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.data.system.PrivacyManager
import com.manihq.docmind.data.vector.RoomVectorStore
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.model.AiProviderType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class SettingsAndPrivacyTest {
    private fun settings(scope: TestScope) = DataStoreSettingsRepository(
        PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { File.createTempFile("settings", ".preferences_pb").also { it.delete() } },
    )

    @Test
    fun switchingProviderRevokesConsent() = runTest(UnconfinedTestDispatcher()) {
        val repo = settings(this)
        repo.setAiProvider(AiProviderType.BACKEND)
        repo.setRemoteAiConsent(true)
        assertTrue(repo.settings.first().remoteAiConsent)
        repo.setAiProvider(AiProviderType.BACKEND)
        assertTrue(repo.settings.first().remoteAiConsent, "re-selecting the same provider keeps consent")
        repo.setAiProvider(AiProviderType.GEMINI_DEV)
        assertFalse(repo.settings.first().remoteAiConsent)
        repo.setUserName("  Mani  ")
        assertEquals("Mani", repo.settings.first().userName)
    }

    @Test
    fun deleteAllDataRemovesEverythingAndRevokesConsent() = runTest(UnconfinedTestDispatcher()) {
        val db = inMemoryDb()
        val clock = FakeClock()
        val docs = RoomDocumentRepository(db, FileStorage(context()), clock)
        val chats = RoomConversationRepository(db, SeqIds(), clock)
        val prefs = settings(this)
        var cancelled = false
        val scheduler = object : ProcessingScheduler {
            override fun enqueue(documentId: String) {}
            override fun retry(documentId: String) {}
            override fun cancel(documentId: String) {}
            override fun cancelAll() { cancelled = true }
        }
        docs.insert(document("a")); docs.insert(document("b"))
        chats.createConversation(null, "General")
        prefs.setAiProvider(AiProviderType.BACKEND); prefs.setRemoteAiConsent(true)

        val privacy = PrivacyManager(docs, chats, scheduler, prefs, RoomVectorStore(db.embeddingDao()))
        privacy.deleteAllData()

        assertTrue(cancelled)
        assertTrue(docs.observeDocuments().first().isEmpty())
        assertTrue(chats.observeConversations(null, 10).first().isEmpty())
        assertFalse(prefs.settings.first().remoteAiConsent)
        db.close()
    }
}
