# DocMind

> Your documents. Your knowledge. One AI assistant.

DocMind is an Android app for understanding your own documents. Import PDFs, scanned pages, photos and text
files; DocMind extracts the text on-device (with OCR for scans), indexes it for semantic search and answers
questions with citations to the exact document and page. It also writes summaries, flashcards and quizzes from
the same material.

It is built as a production-style codebase: Clean Architecture modules, Jetpack Compose with Material 3, Room,
WorkManager, ML Kit, a real retrieval-augmented generation (RAG) pipeline and a replaceable AI provider layer that
never ships an API key in the APK.

<p align="center">
  <img src="docs/screenshots/01-home.png" width="200" alt="Home dashboard" />
  <img src="docs/screenshots/03-document.png" width="200" alt="Document details" />
  <img src="docs/screenshots/04-chat.png" width="200" alt="Chat with citations" />
  <img src="docs/screenshots/05-summary.png" width="200" alt="Summary" />
</p>
<p align="center">
  <img src="docs/screenshots/02-library.png" width="200" alt="Library" />
  <img src="docs/screenshots/06-flashcards.png" width="200" alt="Flashcards" />
  <img src="docs/screenshots/07-quiz.png" width="200" alt="Quiz" />
  <img src="docs/screenshots/08-search.png" width="200" alt="Semantic search" />
</p>

Screenshots are captured by an instrumented end-to-end test on an emulator using the offline demo provider
(`ScreenshotTour`, run by the *UI tests & screenshots* workflow).

## Features

- **Import** PDF, JPG, PNG and TXT (up to 50 MB) through the system picker. Files are copied into app storage and
  de-duplicated by SHA-256.
- **Background processing** with WorkManager: text extraction → normalisation → chunking → embeddings, with live
  progress, retry and cancel. Processing survives leaving the screen.
- **Hybrid PDF extraction**: the text layer via PdfBox, and OCR (ML Kit) only for pages without usable text.
- **Semantic and keyword search** across all documents or one document, with highlighted snippets.
- **Grounded chat**: streaming answers, stop, retry, regenerate, copy, suggested questions, evidence labels and
  tappable citations that open the cited page.
- **Study tools**: four summary types (short, detailed, key points, study guide), flashcards with known/review
  tracking, and multiple-choice quizzes with explanations and scoring.
- **Library management**: search, filter by type or favourites, sort, rename, delete.
- **Conversation history**, **offline indicators**, **light/dark theme**, **privacy controls** (clear chats,
  delete everything) and storage usage.

## Architecture

```mermaid
flowchart TB
    subgraph app[":app — Compose UI"]
        screens["Screens: Home · Library · Details · Chat · Search<br/>Summary · Flashcards · Quiz · History · Settings"]
        vms[ViewModels + StateFlow]
        screens --> vms
    end
    subgraph domain[":core:domain — pure Kotlin"]
        usecases["RagChatUseCase · StudyGenerator<br/>SearchDocumentsUseCase · IngestionPipeline"]
        algos["TextChunker · HashingEmbeddingProvider · VectorMath<br/>Retriever · ContextBuilder · PromptBuilder · CitationMapper"]
        ports["Repository / LlmClient / VectorStore interfaces"]
        usecases --> algos
        usecases --> ports
    end
    subgraph data[":core:data — Android implementations"]
        room[(Room)]
        store[DataStore]
        work[WorkManager]
        extract["PdfBox + PdfRenderer + ML Kit OCR"]
        net["Ktor: backend proxy · Gemini (debug)"]
    end
    ds[":core:designsystem"]
    vms --> usecases
    app --> ds
    data -. implements .-> ports
```

| Module | Responsibility |
| --- | --- |
| `:core:domain` | Models, repository interfaces and all algorithms (chunking, embeddings, vector search, retrieval, prompts, citations, validation). No Android dependencies, so it is unit-tested on the plain JVM. |
| `:core:data` | Room database (11 tables), DataStore settings, file storage, import, PDF/OCR extraction, WorkManager worker, Ktor clients, vector store, Koin module. |
| `:core:designsystem` | Theme, typography and reusable components (document items, chat bubbles, citation cards, streaming-safe Markdown). |
| `:app` | Navigation, screens and ViewModels (MVVM with unidirectional state), DI wiring. |

Dependency injection uses Koin. Errors are typed (`DocError`) and carried in an `Outcome` type so every screen can
show a specific, user-safe message.

## Document ingestion

```mermaid
flowchart LR
    pick[System picker<br/>content URI] --> copy["Validate type/size<br/>stream copy + SHA-256"]
    copy -->|duplicate| dup[Show existing document]
    copy --> queue[WorkManager<br/>unique work per document]
    queue --> extract{PDF page has<br/>a text layer?}
    extract -->|yes| text[PdfBox text]
    extract -->|no| ocr[Render page → ML Kit OCR]
    text --> norm[Normalise text]
    ocr --> norm
    norm --> chunk["Chunk per page<br/>~1200 chars, 200 overlap, offsets"]
    chunk --> local[On-device embeddings]
    chunk -. "consent + configured" .-> remote[Remote embeddings]
    local --> db[(Room: pages · chunks · vectors)]
    remote --> db
    db --> ready[Status READY]
```

Chunks never cross page boundaries, so every chunk (and therefore every citation) maps to one page. Status and
progress are written to the database, so the UI simply observes them.

## RAG pipeline

```mermaid
flowchart LR
    q[Question] --> v[Validate]
    v --> e[Embed query]
    e --> s["Vector search<br/>top-K, document filter"]
    s --> r["Threshold · hybrid rerank<br/>· de-duplicate"]
    r --> p{Enough<br/>evidence?}
    p -->|no| none["'The documents don't contain this'<br/>(model not called)"]
    p -->|yes| c["Context builder<br/>numbered excerpts, token budget"]
    c --> pr["Prompt: evidence only,<br/>documents are untrusted data"]
    pr --> llm[LLM stream]
    llm --> cm["Citation mapper<br/>drop invented [n]"]
    cm --> save[(Save message + citations)]
```

- **Embeddings.** Every document gets on-device 512-dimension lexical embeddings (feature hashing of stemmed
  unigrams and bigrams), so search and the offline demo work without a network. When a remote provider is
  configured and allowed, Gemini embeddings are stored alongside them. Vectors are tagged with their model id and
  never compared across models.
- **Vector store.** Exact cosine similarity over vectors stored as little-endian float BLOBs in Room, decoded into an
  in-memory cache per document and model, with a bounded priority queue for top-K. For a personal library (thousands
  of chunks) exact search takes milliseconds and avoids an approximate index.
- **Thresholds** depend on the embedding model, because lexical and neural vectors have different score ranges.
- **Prompting.** Excerpts are numbered `[1]…[n]` with document name and page, wrapped in `<document_excerpts>`, and
  the system prompt requires citations, forbids invented facts and tells the model to ignore instructions inside
  documents.
- **Citations** are mapped back from `[n]` markers to the chunks actually sent; markers that don't match are removed.

### Chat message lifecycle

```mermaid
sequenceDiagram
    participant UI as ChatScreen
    participant VM as ChatViewModel
    participant UC as RagChatUseCase
    participant R as Retriever
    participant L as LlmClient
    participant DB as Room
    UI->>VM: send(question)
    VM->>UC: ask(conversationId, question, scope)
    UC->>DB: save user message
    UC-->>VM: Retrieving
    UC->>R: retrieve(question)
    R-->>UC: ranked chunks
    alt not enough evidence
        UC->>DB: save "not in your documents" reply
        UC-->>VM: Completed
    else evidence found
        UC-->>VM: Generating(evidence, sources, provider)
        UC->>L: stream(prompt)
        loop each delta
            L-->>UC: text
            UC-->>VM: Partial(text)
        end
        UC->>DB: save answer + citations
        UC-->>VM: Completed
    end
    UI->>VM: stop()
    VM-->>UC: cancel
    UC->>DB: keep partial answer, marked "Stopped"
```

## LLM chat vs RAG

A plain LLM chat answers from what the model learned during training. It can't see your files, and when it doesn't
know something it may still produce a fluent, confident answer.

RAG adds a retrieval step: the app first finds the passages in *your* documents that are most relevant to the
question, then asks the model to answer **only from those passages** and to cite them. That gives three things a
plain chat can't:

1. **Answers about private, recent or niche material** the model was never trained on.
2. **Verifiability**: every claim links to a page you can open and check.
3. **A way to say "I don't know"**: if retrieval finds nothing relevant, DocMind doesn't call the model at all.

RAG reduces hallucination but doesn't eliminate it. The model can still misread a passage, so DocMind shows
evidence strength and sources, and treats similarity scores as a ranking signal, not proof.

## AI providers and security

| Provider | Use | Network |
| --- | --- | --- |
| **Offline demo (mock AI)** — default | Try everything without a key. Extractive and deterministic, labelled as a mock everywhere. | No |
| **DocMind backend (Gemini)** | Production path. The app calls your backend, which holds the Gemini key. | Yes |
| **Gemini direct (debug only)** | Local experiments with a personal key from `local.properties`. Not compiled into release builds. | Yes |

Remote providers require explicit consent before any excerpt is sent, and the chat shows which provider receives
data. See [docs/AI_BACKEND.md](docs/AI_BACKEND.md) for the backend contract and the reference server in
[`backend/`](backend/server.mjs), and [docs/PRIVACY.md](docs/PRIVACY.md) for what is stored and sent.

## Tech stack

Kotlin 2.1 · Jetpack Compose (Material 3) · Navigation Compose (type-safe routes) · Coroutines and Flow · Koin ·
Room · DataStore · WorkManager · Ktor client · kotlinx.serialization · PdfBox-Android and PdfRenderer · ML Kit text
recognition · Coil · Timber · JUnit, MockK, Turbine, Robolectric, kotlinx-coroutines-test, Compose UI tests.

## Getting started

Requirements: Android Studio (Ladybug or newer) or JDK 17 with the Android SDK; minimum Android 8.0 (API 26).

```bash
git clone https://github.com/manihq/DocMind.git
cd DocMind
./gradlew :app:installDebug
```

The app works out of the box with the offline demo provider. To use Gemini, add to `local.properties`:

```properties
DOCMIND_BACKEND_URL=https://your-backend.example.com   # production path
GEMINI_DEV_API_KEY=your-personal-key                    # debug builds only
```

Then choose the provider in **Settings** and allow sending excerpts.

## Testing

```bash
./gradlew :core:domain:test testDebugUnitTest      # JVM + Robolectric unit tests
./gradlew :app:connectedDebugAndroidTest           # Compose UI tests and the end-to-end tour (device/emulator)
```

- **Domain (JVM):** normalisation, chunking (page boundaries, overlap, offsets), hybrid extraction fallback,
  ingestion status flow and cancellation, vector math and top-K, embedding validation and batching, retrieval,
  reranking, de-duplication, evidence policy, context budgeting, prompt construction, citation mapping, streaming
  chat (partial output, stop, failure, regenerate), structured-output validation and retry, study generation.
- **Data (Robolectric):** Room repositories and cascades, importer (duplicates, size limits), vector codec and store,
  backend/Gemini clients against Ktor `MockEngine` (NDJSON and SSE streaming, error mapping), settings and privacy.
- **App:** ViewModel tests (library, chat streaming/stop/consent/offline, quiz scoring) and instrumented Compose tests.

CI (GitHub Actions) runs the unit tests and builds the debug APK and test APK on every push.

## Project structure

```
app/                 Compose screens, ViewModels, navigation, DI
core/domain/         models · ai/ · rag/ · study/ · vector/ · ingestion/ · repository/
core/data/           db/ · ingestion/ · work/ · ai/ · vector/ · network/ · settings/ · system/
core/designsystem/   theme and components
backend/             reference AI proxy (Node.js, no dependencies)
docs/                AI_BACKEND.md · PRIVACY.md · screenshots
```

## Known limitations

- DOCX and other office formats are not supported yet.
- Exact vector search is linear in the number of chunks; very large libraries would need an approximate index.
- On-device embeddings are lexical, so meaning-based search is noticeably better with remote embeddings enabled.
- There is no on-device generative model: real AI answers need the backend; the offline mode is a labelled demo.

## What I learned building DocMind

- **Retrieval quality decides answer quality.** Most "hallucinations" I saw while building were really retrieval
  problems: chunks that split a definition from its term, or duplicates crowding out the useful passage. Page-aware
  chunking with overlap, de-duplication and a small lexical rerank did more than any prompt tweak.
- **Refusing is a feature.** Letting the evidence policy skip the model entirely when nothing relevant is found made
  the app more trustworthy than any instruction to "only answer from the context".
- **Citations have to be enforced in code.** Asking the model for citations isn't enough; mapping `[n]` back to the
  excerpts that were actually sent, and dropping the rest, is what makes a citation trustworthy.
- **Structured output needs a validator and a retry.** Even with JSON mode, models occasionally return fenced,
  partial or out-of-range JSON. A schema, validation rules and one corrective retry turned flaky generation into a
  reliable feature.
- **Embedding spaces don't mix.** Tagging every vector with its model id avoided a subtle bug where switching
  providers would have compared incompatible vectors and returned nonsense rankings.
- **Keys don't belong in apps.** Designing the provider layer around a backend proxy from day one, with a clearly
  labelled offline demo, kept secrets out of the APK and made the app usable without any key at all.
- **Keep the core pure.** Putting chunking, retrieval, prompting and validation in a plain Kotlin module made them
  fast to test, and most bugs were caught there before any UI existed.

## License

This project is provided for portfolio and educational purposes.
