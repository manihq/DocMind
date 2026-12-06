package com.manihq.docmind

import androidx.lifecycle.SavedStateHandle
import com.manihq.docmind.data.system.ConnectivityObserver
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.AppSettings
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.Conversation
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.model.MessageRole
import com.manihq.docmind.domain.rag.ChatEvent
import com.manihq.docmind.domain.rag.RagChatUseCase
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.feature.chat.ChatViewModel
import com.manihq.docmind.feature.chat.Generation
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())

    private val settingsFlow = MutableStateFlow(AppSettings(onboardingCompleted = true))
    private val online = MutableStateFlow(true)
    private val chat = mockk<RagChatUseCase>()
    private val conversations = mockk<ConversationRepository>(relaxed = true) {
        coEvery { createConversation("d", any()) } returns Conversation("conv", "d", "New conversation", 0, 0)
        every { observeMessages(any()) } returns flowOf(emptyList())
    }
    private val documents = mockk<DocumentRepository> {
        every { observeDocument("d") } returns flowOf(doc("d"))
        every { observeDocuments(any()) } returns flowOf(listOf(doc("d")))
    }
    private val settings = mockk<SettingsRepository>(relaxed = true) { every { settings } returns settingsFlow }
    private val connectivity = mockk<ConnectivityObserver> { every { isOnline } returns online }

    private fun viewModel() = ChatViewModel(SavedStateHandle(mapOf("documentId" to "d")), chat, conversations, documents, settings, connectivity)

    private val answer = ChatMessage("m", "conv", MessageRole.ASSISTANT, "Answer [1]", 1, evidence = EvidenceLevel.STRONG)

    @Test
    fun streamingUpdatesGenerationAndCreatesTheConversationOnce() = runTest {
        every { chat.ask("conv", "What is it?", setOf("d")) } returns flow {
            emit(ChatEvent.Retrieving)
            delay(10)
            emit(ChatEvent.Generating(EvidenceLevel.STRONG, 2, "Offline demo (mock AI)"))
            emit(ChatEvent.Partial("Ans"))
            delay(10)
            emit(ChatEvent.Completed(answer))
        }
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        assertEquals("Doc d", vm.state.value.title)
        assertEquals(4, vm.state.value.suggestions.size)

        vm.send("What is it?")
        runCurrent()
        assertEquals(Generation.Retrieving, vm.state.value.generation)
        advanceTimeBy(11)
        val streaming = vm.state.value.generation
        assertIs<Generation.Streaming>(streaming)
        assertEquals("Ans", streaming.text)
        assertEquals(2, streaming.sources)
        advanceUntilIdle()
        assertEquals(Generation.Idle, vm.state.value.generation)

        every { chat.ask("conv", "Again?", setOf("d")) } returns flowOf(ChatEvent.Completed(answer))
        vm.send("Again?")
        advanceUntilIdle()
        coVerify(exactly = 1) { conversations.createConversation("d", any()) }
    }

    @Test
    fun stopCancelsGeneration() = runTest {
        every { chat.ask(any(), any(), any()) } returns flow {
            emit(ChatEvent.Generating(EvidenceLevel.PARTIAL, 1, "Mock"))
            emit(ChatEvent.Partial("Half"))
            awaitCancellation()
        }
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        vm.send("Long question")
        runCurrent()
        assertTrue(vm.state.value.isBusy)
        vm.send("Ignored while busy")
        verify(exactly = 1) { chat.ask(any(), any(), any()) }

        vm.stop()
        runCurrent()
        assertEquals(Generation.Idle, vm.state.value.generation)
        assertNull(vm.state.value.error)
    }

    @Test
    fun consentErrorCanBeGrantedAndRetried() = runTest {
        settingsFlow.value = settingsFlow.value.copy(aiProvider = AiProviderType.BACKEND)
        every { chat.ask(any(), any(), any()) } returns flowOf(ChatEvent.Failed(DocError.ConsentRequired(), null))
        every { conversations.observeMessages("conv") } returns flowOf(listOf(ChatMessage("u", "conv", MessageRole.USER, "Q?", 0)))
        every { chat.regenerate("conv", setOf("d")) } returns flowOf(ChatEvent.Completed(answer))
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }

        vm.send("Q?")
        advanceUntilIdle()
        assertIs<DocError.ConsentRequired>(vm.state.value.error)
        assertTrue(vm.state.value.needsConsent)

        vm.grantConsentAndRetry()
        advanceUntilIdle()
        coVerify { settings.setRemoteAiConsent(true) }
        verify { chat.regenerate("conv", setOf("d")) }
        assertNull(vm.state.value.error)
    }

    @Test
    fun remoteProviderIsBlockedOfflineButMockIsNot() = runTest {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        online.value = false
        runCurrent()
        assertTrue(!vm.state.value.offlineBlocked, "offline demo keeps working")
        settingsFlow.value = settingsFlow.value.copy(aiProvider = AiProviderType.BACKEND, remoteAiConsent = true)
        runCurrent()
        assertTrue(vm.state.value.offlineBlocked)
    }
}
