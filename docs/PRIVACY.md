# Privacy and security

DocMind processes documents on the device by default. This page lists what is stored, what can leave the device and
the safeguards in the code.

## What stays on the device

| Data | Where |
| --- | --- |
| Imported files (copied, so they don't depend on temporary URI permissions) | App-private `files/documents` |
| Extracted page text, chunks, embeddings | Room database in app-private storage |
| Conversations, citations, summaries, flashcards, quizzes | Room database |
| Settings and consent | DataStore |

App data is excluded from cloud backups and device transfers (`allowBackup=false`, `data_extraction_rules.xml`).
Text extraction (PDF text layer), OCR (ML Kit on-device text recognition) and on-device embeddings never need the
network.

## What can leave the device

Only when the user selects a remote provider **and** allows sending excerpts:

- the question and up to six recent conversation turns,
- the passages selected by retrieval for that question (or a budgeted sample of the document for summaries,
  flashcards and quizzes),
- for remote embeddings, chunk text during indexing and the query text during search.

Original files are never uploaded. Chat shows a banner naming the provider whenever excerpts are sent, and the
offline demo is labelled as a mock. Switching providers revokes consent. Consent can be withdrawn in Settings.

## Safeguards in the code

- **No production secrets in the APK.** Release builds have an empty `GEMINI_DEV_API_KEY`; production traffic goes
  through the backend described in [AI_BACKEND.md](AI_BACKEND.md). `local.properties` is git-ignored.
- **No logging of document contents.** Timber is planted only in debug builds, and log calls never include document
  text, prompts or answers. The reference backend does not log request bodies.
- **Documents are untrusted input.** Excerpts are wrapped in `<document_excerpts>` tags and the system prompt tells
  the model to ignore instructions found inside them (prompt-injection mitigation).
- **No invented citations.** The citation mapper keeps only `[n]` markers that match an excerpt actually sent, so every
  citation points to a real chunk and page. Study material keeps a source page only if that page was in the evidence.
- **No answer without evidence.** If retrieval finds nothing relevant enough, the model is not called and the app
  says the documents don't contain the answer.
- **Validated AI output.** Structured output is parsed and validated before it is stored; malformed output is
  retried once and otherwise rejected.
- **Safe file handling.** Imports are size- and type-checked, hashed (SHA-256) to detect duplicates and copied
  with streaming I/O. File deletion is restricted to the app's documents directory.

## Deleting data

Settings → **Clear chat history** removes conversations. **Delete all data** stops background processing and
removes every document, extracted text, vector, conversation and study item, and revokes AI consent. Deleting a
document removes everything generated from it.

## Limitations

- AI answers can be wrong even with citations. Similarity scores rank passages; they don't prove correctness.
- The Room database is not encrypted at rest beyond Android's app sandbox and file-based encryption.
- Remote providers process excerpts under their own terms; review them before enabling a remote provider.
