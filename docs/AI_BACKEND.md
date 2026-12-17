# AI backend

DocMind never ships a production Gemini API key in the APK. Any key inside an app can be extracted, so production
requests go through a backend you control. The backend holds the key, enforces limits and forwards requests.

```mermaid
flowchart LR
    App[DocMind app] -- "question + top excerpts (HTTPS)" --> Proxy[Your backend]
    Proxy -- "API key added server-side" --> Gemini[Gemini API]
    Gemini --> Proxy --> App
```

## Providers in the app

| Provider | Where it is available | What it needs | Sends data off the device |
| --- | --- | --- | --- |
| Offline demo (mock AI) | All builds (default) | Nothing | No |
| DocMind backend (Gemini) | All builds | `DOCMIND_BACKEND_URL` at build time and user consent | Question and selected excerpts |
| Gemini direct (debug only) | Debug builds only | `GEMINI_DEV_API_KEY` in `local.properties` and user consent | Question and selected excerpts |

The offline demo is not a language model. It builds extractive answers and study material from the retrieved
passages so the whole pipeline can be tried without a network. The UI labels it everywhere it is used.

Remote providers are only used after the user allows sending excerpts. Consent is stored per provider: switching
providers turns it off again. Original files are never uploaded; only the question, recent conversation turns and
the passages selected for that request are sent.

## Configure the app

`local.properties` (git-ignored):

```properties
# Production path: your backend's base URL
DOCMIND_BACKEND_URL=https://docmind-api.example.com

# Development only. Compiled into debug builds, always blank in release builds.
GEMINI_DEV_API_KEY=your-personal-key
```

Both values can also be set as environment variables of the same name (useful in CI). Then pick the provider in
**Settings → AI provider** and allow sending excerpts.

## Run the reference backend

`backend/server.mjs` is a dependency-free Node.js 20+ server that implements the contract below.

```bash
GEMINI_API_KEY=your-server-key node backend/server.mjs
# Android emulator → your machine: DOCMIND_BACKEND_URL=http://10.0.2.2:8080
```

Debug builds allow plain HTTP only to `10.0.2.2` and `localhost`; everything else, and every release build, requires HTTPS. Deploy the backend behind HTTPS (Cloud Run, Fly.io,
a VM with a reverse proxy, etc.). Before real users:

- Put authentication in front of it (for example Firebase App Check or signed-in users) and add the header in
  `createHttpClient` (`core/data/.../network/Http.kt`). `DOCMIND_APP_TOKEN` is only a basic shared-secret gate for
  testing; a shared token inside an APK is not a security boundary.
- Replace the in-memory rate limiter with your platform's quotas.
- Do not log request bodies: they contain document text.

## Contract

All requests are `POST` with `Content-Type: application/json`.

### `POST /v1/chat/stream`

```json
{
  "system": "You are DocMind...",
  "messages": [{ "role": "user", "text": "<document_excerpts>...</document_excerpts>\n\nQuestion: ..." }],
  "temperature": 0.2,
  "maxOutputTokens": 1024,
  "json": false
}
```

Response: `application/x-ndjson`, one JSON object per line.

```
{"delta":"Employees receive "}
{"delta":"25 days of leave [1]."}
{"done":true}
```

A line `{"error":"..."}` reports a failure after streaming started. Closing the connection cancels generation
(the app does this when the user taps **Stop**).

### `POST /v1/chat`

Same request body. Response: `{"text": "..."}`. Used for structured generation (summaries, flashcards, quizzes)
with `"json": true`; the app validates the JSON and retries once with the validation error if it is malformed.

### `POST /v1/embeddings`

```json
{ "texts": ["chunk one", "chunk two"], "task": "DOCUMENT" }
```

`task` is exactly `DOCUMENT` for indexing or `QUERY` for search queries (upper case; the reference server also
accepts lower case from older app builds). It selects Gemini's asymmetric `RETRIEVAL_DOCUMENT` / `RETRIEVAL_QUERY`
embeddings, so sending the wrong value quietly lowers search quality. Response:

```json
{ "model": "gemini-embedding-001-768", "vectors": [[0.01, -0.2, ...], [...]] }
```

`model` identifies the vector space (model and dimensionality). The app stores every vector under
`backend:<model>` and never compares vectors from different models. Remote embeddings are optional: on-device
embeddings are always created, so search works offline.

### `GET /v1/embeddings/model`

Response: `{ "model": "gemini-embedding-001-768" }`, the same value `POST /v1/embeddings` returns. The app reads it
before searching, so it knows whether documents were indexed with the current model. When the model changes,
documents indexed with the old one are listed under Settings → AI provider for re-indexing, and search uses the
on-device index for them until then.

### Errors

Use HTTP status codes: `400` invalid request, `401/403` unauthenticated, `413` too large, `429` rate limited,
`5xx` upstream failure. The app maps them to user-facing messages and offers retry.
