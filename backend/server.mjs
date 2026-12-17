// DocMind reference AI backend (Node.js 20+, no dependencies).
//
// The Android app never holds the Gemini key. It calls this proxy, which adds the key, applies limits and forwards
// requests to Gemini. Deploy it behind HTTPS and your own authentication before real use. See docs/AI_BACKEND.md.
//
//   GEMINI_API_KEY=... DOCMIND_APP_TOKEN=... node backend/server.mjs
import http from "node:http";

const PORT = Number(process.env.PORT ?? 8080);
const GEMINI_API_KEY = process.env.GEMINI_API_KEY;
const APP_TOKEN = process.env.DOCMIND_APP_TOKEN ?? "";
const CHAT_MODEL = process.env.CHAT_MODEL ?? "gemini-2.0-flash";
const EMBEDDING_MODEL = process.env.EMBEDDING_MODEL ?? "gemini-embedding-001";
const EMBEDDING_DIMENSIONS = 768;
// Identifies the vector space. The app stores it with every vector, so changing the model or the
// dimensionality here makes the app re-index instead of comparing incompatible vectors.
const EMBEDDING_MODEL_ID = `${EMBEDDING_MODEL}-${EMBEDDING_DIMENSIONS}`;
const BASE = "https://generativelanguage.googleapis.com/v1beta";
const MAX_BODY_BYTES = 256 * 1024;
const MAX_REQUESTS_PER_MINUTE = Number(process.env.MAX_REQUESTS_PER_MINUTE ?? 30);

if (!GEMINI_API_KEY) {
  console.error("Set GEMINI_API_KEY");
  process.exit(1);
}

// Very small in-memory rate limiter per client address. Use your platform's limiter in production.
const hits = new Map();
function rateLimited(ip) {
  const now = Date.now();
  const recent = (hits.get(ip) ?? []).filter((t) => now - t < 60_000);
  recent.push(now);
  hits.set(ip, recent);
  return recent.length > MAX_REQUESTS_PER_MINUTE;
}

async function readJson(req) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) throw Object.assign(new Error("Request too large"), { status: 413 });
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString("utf8"));
}

function toGemini(body) {
  if (typeof body.system !== "string" || !Array.isArray(body.messages)) {
    throw Object.assign(new Error("Invalid request"), { status: 400 });
  }
  return {
    systemInstruction: { parts: [{ text: body.system }] },
    contents: body.messages.map((m) => ({ role: m.role === "model" ? "model" : "user", parts: [{ text: String(m.text ?? "") }] })),
    generationConfig: {
      temperature: Math.min(Math.max(Number(body.temperature ?? 0.2), 0), 1),
      maxOutputTokens: Math.min(Number(body.maxOutputTokens ?? 1024), 4096),
      ...(body.json ? { responseMimeType: "application/json" } : {}),
    },
  };
}

const textOf = (data) => (data.candidates?.[0]?.content?.parts ?? []).map((p) => p.text ?? "").join("");

async function gemini(path, payload, signal) {
  const res = await fetch(`${BASE}/${path}`, {
    method: "POST",
    headers: { "content-type": "application/json", "x-goog-api-key": GEMINI_API_KEY },
    body: JSON.stringify(payload),
    signal,
  });
  if (!res.ok) throw Object.assign(new Error(`Upstream ${res.status}`), { status: res.status === 429 ? 429 : 502 });
  return res;
}

async function chat(body, res, signal) {
  const upstream = await gemini(`models/${CHAT_MODEL}:generateContent`, toGemini(body), signal);
  send(res, 200, { text: textOf(await upstream.json()) });
}

// Streams newline-delimited JSON: {"delta":"..."} lines, then {"done":true}.
async function chatStream(body, res, signal) {
  const upstream = await gemini(`models/${CHAT_MODEL}:streamGenerateContent?alt=sse`, toGemini(body), signal);
  res.writeHead(200, { "content-type": "application/x-ndjson", "cache-control": "no-store" });
  const decoder = new TextDecoder();
  let buffer = "";
  try {
    for await (const chunk of upstream.body) {
      buffer += decoder.decode(chunk, { stream: true });
      let newline;
      while ((newline = buffer.indexOf("\n")) >= 0) {
        const line = buffer.slice(0, newline).trim();
        buffer = buffer.slice(newline + 1);
        if (!line.startsWith("data:")) continue;
        const delta = textOf(JSON.parse(line.slice(5)));
        if (delta) res.write(JSON.stringify({ delta }) + "\n");
      }
    }
    res.write(JSON.stringify({ done: true }) + "\n");
  } catch (e) {
    if (!signal.aborted) res.write(JSON.stringify({ error: "upstream_error" }) + "\n");
  }
  res.end();
}

async function embeddings(body, res, signal) {
  if (!Array.isArray(body.texts) || body.texts.length === 0 || body.texts.length > 100) {
    throw Object.assign(new Error("texts must contain 1-100 items"), { status: 400 });
  }
  // Case-insensitive: older app builds send "query" / "document" in lower case.
  const taskType = String(body.task ?? "").toUpperCase() === "QUERY" ? "RETRIEVAL_QUERY" : "RETRIEVAL_DOCUMENT";
  const upstream = await gemini(`models/${EMBEDDING_MODEL}:batchEmbedContents`, {
    requests: body.texts.map((text) => ({
      model: `models/${EMBEDDING_MODEL}`,
      content: { parts: [{ text: String(text).slice(0, 8000) }] },
      taskType,
      outputDimensionality: EMBEDDING_DIMENSIONS,
    })),
  }, signal);
  const data = await upstream.json();
  send(res, 200, { model: EMBEDDING_MODEL_ID, vectors: data.embeddings.map((e) => e.values) });
}

function send(res, status, body) {
  res.writeHead(status, { "content-type": "application/json", "cache-control": "no-store" });
  res.end(JSON.stringify(body));
}

const routes = { "/v1/chat": chat, "/v1/chat/stream": chatStream, "/v1/embeddings": embeddings };

http.createServer(async (req, res) => {
  const route = routes[req.url];
  if (req.method === "GET" && req.url === "/health") return send(res, 200, { ok: true });
  if (req.method === "GET" && req.url === "/v1/embeddings/model") {
    if (APP_TOKEN && req.headers.authorization !== `Bearer ${APP_TOKEN}`) return send(res, 401, { error: "unauthorized" });
    return send(res, 200, { model: EMBEDDING_MODEL_ID });
  }
  if (req.method !== "POST" || !route) return send(res, 404, { error: "not_found" });
  if (APP_TOKEN && req.headers.authorization !== `Bearer ${APP_TOKEN}`) return send(res, 401, { error: "unauthorized" });
  if (rateLimited(req.socket.remoteAddress ?? "unknown")) return send(res, 429, { error: "rate_limited" });

  const controller = new AbortController();
  res.on("close", () => controller.abort()); // the app cancelled ("Stop generating") or disconnected
  try {
    // Request bodies contain document excerpts: never log them.
    await route(await readJson(req), res, controller.signal);
  } catch (e) {
    if (!res.headersSent) send(res, e.status ?? 500, { error: e.status === 429 ? "rate_limited" : "request_failed" });
    else res.end();
  }
}).listen(PORT, () => console.log(`DocMind backend listening on :${PORT}`));
