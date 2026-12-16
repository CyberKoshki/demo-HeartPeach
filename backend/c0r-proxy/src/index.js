const UPSTREAM_URL = "https://api.c0r.ai/v1/barcode/";
const MAX_RESPONSE_BYTES = 1_048_576;
const UPSTREAM_TIMEOUT_MS = 8_000;
const MAX_CALLS_PER_24_HOURS = 90;
const DAY_IN_MILLISECONDS = 24 * 60 * 60 * 1_000;
const BARCODE_PATTERN = /^(?:\d{8}|\d{12}|\d{13}|\d{14})$/;

function jsonResponse(body, status, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...extraHeaders,
    },
  });
}

async function readLimitedJson(response) {
  if (!response.body) {
    throw new Error("empty_upstream_body");
  }

  const reader = response.body.getReader();
  const chunks = [];
  let totalBytes = 0;

  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      totalBytes += value.byteLength;
      if (totalBytes > MAX_RESPONSE_BYTES) {
        await reader.cancel();
        throw new Error("upstream_response_too_large");
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }

  const bytes = new Uint8Array(totalBytes);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }

  const body = new TextDecoder().decode(bytes);
  JSON.parse(body);
  return body;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method !== "GET") {
      return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET" });
    }

    const barcode = url.pathname.match(/^\/v1\/barcode\/([^/]+)$/)?.[1];
    if (!barcode || !BARCODE_PATTERN.test(barcode) || url.search) {
      return jsonResponse({ error: "invalid_barcode" }, 400);
    }

    const apiKey = env.C0R_API_KEY;
    if (!apiKey || !apiKey.startsWith("fdb_") || /\s/.test(apiKey)) {
      return jsonResponse({ error: "upstream_not_configured" }, 503);
    }

    const clientIp = request.headers.get("CF-Connecting-IP");
    if (!clientIp) {
      return jsonResponse({ error: "client_ip_unavailable" }, 503);
    }

    try {
      const { success } = await env.C0R_RATE_LIMITER.limit({ key: clientIp });
      if (!success) {
        return jsonResponse({ error: "rate_limited" }, 429, { "Retry-After": "60" });
      }
    } catch {
      return jsonResponse({ error: "rate_limiter_unavailable" }, 503);
    }

    let quotaReserved;
    try {
      quotaReserved = await reserveGlobalQuota(env.DB, Date.now());
    } catch {
      return jsonResponse({ error: "quota_store_unavailable" }, 503);
    }
    if (!quotaReserved) {
      return jsonResponse({ error: "daily_quota_exceeded" }, 429);
    }

    let upstream;
    try {
      upstream = await fetch(`${UPSTREAM_URL}${barcode}`, {
        method: "GET",
        headers: {
          Accept: "application/json",
          "X-API-Key": apiKey,
        },
        signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS),
      });
    } catch {
      return jsonResponse({ error: "upstream_unavailable" }, 502);
    }

    if (upstream.status === 401 || upstream.status === 403 || upstream.status === 429) {
      return jsonResponse(
        { error: `upstream_http_${upstream.status}` },
        upstream.status,
        upstream.status === 429 ? { "Retry-After": "60" } : {},
      );
    }
    if (!upstream.ok) {
      return jsonResponse({ error: "upstream_unavailable" }, 502);
    }
    if (!upstream.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
      return jsonResponse({ error: "invalid_upstream_response" }, 502);
    }

    let body;
    try {
      body = await readLimitedJson(upstream);
    } catch {
      return jsonResponse({ error: "invalid_upstream_response" }, 502);
    }

    return new Response(body, {
      status: upstream.status,
      headers: {
        "Cache-Control": "no-store",
        "Content-Type": "application/json; charset=utf-8",
        "X-Content-Type-Options": "nosniff",
      },
    });
  },
};

async function reserveGlobalQuota(database, now) {
  const cutoff = now - DAY_IN_MILLISECONDS;
  const results = await database.batch([
    database
      .prepare("DELETE FROM c0r_proxy_requests WHERE created_at_ms <= ?1")
      .bind(cutoff),
    database
      .prepare(
        `INSERT INTO c0r_proxy_requests (created_at_ms)
         SELECT ?1
         WHERE (SELECT COUNT(*) FROM c0r_proxy_requests WHERE created_at_ms > ?2) < ?3`,
      )
      .bind(now, cutoff, MAX_CALLS_PER_24_HOURS),
  ]);
  return results[1]?.meta?.changes === 1;
}
