const FIREBASE_SIGNING_KEYS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const GEMINI_MODEL = "gemini-3.5-flash-lite";
const MAX_BODY_CHARS = 32_000;
const MAX_MESSAGE_CHARS = 8_000;
const MAX_MESSAGES = 13;

let signingKeysCache = null;
let signingKeysExpiresAt = 0;

class InvalidFirebaseTokenError extends Error {}

function jsonResponse(status, value) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function decodeBase64Url(value) {
  const base64 = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = base64.padEnd(Math.ceil(base64.length / 4) * 4, "=");
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) {
    bytes[index] = binary.charCodeAt(index);
  }
  return bytes;
}

function decodeJsonPart(value) {
  return JSON.parse(new TextDecoder().decode(decodeBase64Url(value)));
}

async function getFirebaseSigningKeys(forceRefresh = false) {
  if (!forceRefresh && signingKeysCache && Date.now() < signingKeysExpiresAt) {
    return signingKeysCache;
  }

  const response = await fetch(FIREBASE_SIGNING_KEYS_URL, {
    signal: AbortSignal.timeout(5_000),
  });
  if (!response.ok) {
    throw new Error("Firebase signing keys are temporarily unavailable.");
  }
  const document = await response.json();
  if (!Array.isArray(document.keys) || document.keys.length === 0) {
    throw new Error("Firebase returned no signing keys.");
  }

  const cacheControl = response.headers.get("Cache-Control") || "";
  const maxAgeMatch = cacheControl.match(/max-age=(\d+)/i);
  const maxAgeSeconds = maxAgeMatch
    ? Math.min(Number(maxAgeMatch[1]), 3600)
    : 300;
  signingKeysCache = document.keys;
  signingKeysExpiresAt = Date.now() + maxAgeSeconds * 1000;
  return signingKeysCache;
}

async function verifyFirebaseToken(token, projectId) {
  const parts = token.split(".");
  if (parts.length !== 3 || parts.some((part) => part.length === 0)) {
    throw new InvalidFirebaseTokenError("Malformed Firebase token.");
  }

  let header;
  let claims;
  let signature;
  try {
    header = decodeJsonPart(parts[0]);
    claims = decodeJsonPart(parts[1]);
    signature = decodeBase64Url(parts[2]);
  } catch {
    throw new InvalidFirebaseTokenError("Malformed Firebase token.");
  }

  if (header.alg !== "RS256" || typeof header.kid !== "string") {
    throw new InvalidFirebaseTokenError("Unsupported Firebase token.");
  }
  if (
    claims.iss !== `https://securetoken.google.com/${projectId}` ||
    claims.aud !== projectId ||
    typeof claims.sub !== "string" ||
    claims.sub.length === 0 ||
    claims.sub.length > 128 ||
    !Number.isFinite(claims.exp) ||
    !Number.isFinite(claims.iat) ||
    !Number.isFinite(claims.auth_time)
  ) {
    throw new InvalidFirebaseTokenError("Invalid Firebase token claims.");
  }

  const nowSeconds = Math.floor(Date.now() / 1000);
  if (
    claims.exp <= nowSeconds ||
    claims.iat > nowSeconds + 300 ||
    claims.auth_time > nowSeconds + 300
  ) {
    throw new InvalidFirebaseTokenError("Expired or not-yet-valid token.");
  }

  let keys = await getFirebaseSigningKeys();
  let jwk = keys.find((key) => key.kid === header.kid);
  if (!jwk) {
    keys = await getFirebaseSigningKeys(true);
    jwk = keys.find((key) => key.kid === header.kid);
  }
  if (!jwk) {
    throw new InvalidFirebaseTokenError("Unknown Firebase signing key.");
  }

  const publicKey = await crypto.subtle.importKey(
    "jwk",
    jwk,
    {
      name: "RSASSA-PKCS1-v1_5",
      hash: "SHA-256",
    },
    false,
    ["verify"],
  );
  const signingInput = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const validSignature = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    publicKey,
    signature,
    signingInput,
  );
  if (!validSignature) {
    throw new InvalidFirebaseTokenError("Invalid Firebase token signature.");
  }

  return claims.sub;
}

function parseMessages(payload) {
  if (
    !payload ||
    !Array.isArray(payload.messages) ||
    payload.messages.length === 0 ||
    payload.messages.length > MAX_MESSAGES
  ) {
    return null;
  }

  let systemInstruction = "";
  let totalChars = 0;
  const contents = [];
  for (let index = 0; index < payload.messages.length; index += 1) {
    const message = payload.messages[index];
    if (
      !message ||
      typeof message.content !== "string" ||
      message.content.trim().length === 0 ||
      message.content.length > MAX_MESSAGE_CHARS
    ) {
      return null;
    }
    totalChars += message.content.length;
    if (totalChars > MAX_BODY_CHARS) {
      return null;
    }

    if (message.role === "system") {
      if (index !== 0 || systemInstruction) {
        return null;
      }
      systemInstruction = message.content;
      continue;
    }
    if (message.role !== "user" && message.role !== "assistant") {
      return null;
    }
    contents.push({
      role: message.role === "assistant" ? "model" : "user",
      parts: [{ text: message.content }],
    });
  }

  if (
    contents.length === 0 ||
    contents[contents.length - 1].role !== "user"
  ) {
    return null;
  }
  return { systemInstruction, contents };
}

async function handleChat(request, env) {
  if (!env.FIREBASE_PROJECT_ID || !env.GEMINI_API_KEY) {
    return jsonResponse(503, {
      error: "The AI backend is missing Firebase or Gemini configuration.",
    });
  }

  const clientIp = request.headers.get("CF-Connecting-IP") || "unknown";
  let ipLimit;
  try {
    ipLimit = await env.AI_IP_LIMITER.limit({ key: clientIp });
  } catch {
    return jsonResponse(503, { error: "Request limiting is unavailable." });
  }
  if (!ipLimit.success) {
    return jsonResponse(429, { error: "Request limit reached. Try later." });
  }

  const authorization = request.headers.get("Authorization") || "";
  const tokenMatch = authorization.match(/^Bearer ([A-Za-z0-9._-]+)$/);
  if (!tokenMatch || tokenMatch[1].length > 8192) {
    return jsonResponse(401, { error: "Firebase authentication is required." });
  }

  let userId;
  try {
    userId = await verifyFirebaseToken(
      tokenMatch[1],
      env.FIREBASE_PROJECT_ID,
    );
  } catch (error) {
    if (error instanceof InvalidFirebaseTokenError) {
      return jsonResponse(401, { error: "Firebase authentication is invalid." });
    }
    return jsonResponse(503, {
      error: "Firebase authentication could not be verified.",
    });
  }

  let userLimit;
  try {
    userLimit = await env.AI_USER_LIMITER.limit({ key: userId });
  } catch {
    return jsonResponse(503, { error: "Request limiting is unavailable." });
  }
  if (!userLimit.success) {
    return jsonResponse(429, { error: "Request limit reached. Try later." });
  }

  const contentType = request.headers.get("Content-Type") || "";
  if (!contentType.toLowerCase().startsWith("application/json")) {
    return jsonResponse(415, { error: "A JSON request body is required." });
  }
  const contentLength = Number(request.headers.get("Content-Length"));
  if (Number.isFinite(contentLength) && contentLength > MAX_BODY_CHARS * 4) {
    return jsonResponse(413, { error: "The conversation is too large." });
  }

  let rawBody;
  try {
    rawBody = await request.text();
  } catch {
    return jsonResponse(400, { error: "The request body could not be read." });
  }
  if (rawBody.length > MAX_BODY_CHARS) {
    return jsonResponse(413, { error: "The conversation is too large." });
  }

  let payload;
  try {
    payload = JSON.parse(rawBody);
  } catch {
    return jsonResponse(400, { error: "The request body is not valid JSON." });
  }

  const messages = parseMessages(payload);
  if (!messages) {
    return jsonResponse(400, { error: "The conversation format is invalid." });
  }

  const geminiPayload = {
    contents: messages.contents,
    generationConfig: {
      maxOutputTokens: 512,
      temperature: 0.7,
    },
  };
  if (messages.systemInstruction) {
    geminiPayload.systemInstruction = {
      parts: [{ text: messages.systemInstruction }],
    };
  }

  let upstream;
  try {
    upstream = await fetch(
      `https://generativelanguage.googleapis.com/v1beta/models/${GEMINI_MODEL}:generateContent`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": env.GEMINI_API_KEY,
        },
        body: JSON.stringify(geminiPayload),
        signal: AbortSignal.timeout(20_000),
      },
    );
  } catch {
    return jsonResponse(504, { error: "Gemini did not respond in time." });
  }

  if (!upstream.ok) {
    if (upstream.status === 429) {
      return jsonResponse(429, { error: "Gemini request limit reached." });
    }
    if (upstream.status >= 500) {
      return jsonResponse(503, { error: "Gemini is temporarily unavailable." });
    }
    return jsonResponse(502, { error: "Gemini rejected the request." });
  }

  let result;
  try {
    result = await upstream.json();
  } catch {
    return jsonResponse(502, { error: "Gemini returned an invalid response." });
  }
  const reply = result.candidates?.[0]?.content?.parts
    ?.map((part) => (typeof part.text === "string" ? part.text : ""))
    .join("")
    .trim();
  if (!reply) {
    return jsonResponse(502, {
      error: "Gemini did not return a text response.",
    });
  }
  return jsonResponse(200, { reply });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname !== "/v1/chat") {
      return jsonResponse(404, { error: "Not found." });
    }
    if (request.method !== "POST") {
      return jsonResponse(405, { error: "Method not allowed." });
    }
    return handleChat(request, env);
  },
};
