import assert from "node:assert/strict";
import test from "node:test";
import worker from "../src/index.js";

const BARCODE = "4607053473544";
const TEST_KEY = `fdb_${"test-only-secret"}`;

function makeRequest(path = `/v1/barcode/${BARCODE}`) {
  return new Request(`https://proxy.example${path}`, {
    headers: { "CF-Connecting-IP": "203.0.113.5" },
  });
}

function makeEnv({
  allowed = true,
  quotaAvailable = true,
  quotaStoreAvailable = true,
  apiKey = TEST_KEY,
} = {}) {
  const rateKeys = [];
  const quotaQueries = [];
  return {
    env: {
      C0R_API_KEY: apiKey,
      C0R_RATE_LIMITER: {
        async limit({ key }) {
          rateKeys.push(key);
          return { success: allowed };
        },
      },
      DB: {
        prepare(query) {
          return {
            bind(...values) {
              return { query, values };
            },
          };
        },
        async batch(statements) {
          if (!quotaStoreAvailable) {
            throw new Error("Quota store unavailable.");
          }
          quotaQueries.push(...statements);
          return [
            { meta: { changes: 0 } },
            { meta: { changes: quotaAvailable ? 1 : 0 } },
          ];
        },
      },
    },
    rateKeys,
    quotaQueries,
  };
}

test("valid barcode forwards the server secret only to the fixed upstream", async () => {
  const originalFetch = globalThis.fetch;
  let upstreamUrl;
  let upstreamHeaders;
  globalThis.fetch = async (input, init) => {
    upstreamUrl = String(input);
    upstreamHeaders = new Headers(init.headers);
    return new Response(
      JSON.stringify({
        found: false,
        product: null,
      }),
      { status: 200, headers: { "Content-Type": "application/json" } },
    );
  };

  try {
    const { env, rateKeys, quotaQueries } = makeEnv();
    const response = await worker.fetch(makeRequest(), env);

    assert.equal(response.status, 200);
    assert.equal(upstreamUrl, `https://api.c0r.ai/v1/barcode/${BARCODE}`);
    assert.equal(upstreamHeaders.get("X-API-Key"), TEST_KEY);
    assert.equal(upstreamHeaders.has("Authorization"), false);
    assert.deepEqual(rateKeys, ["203.0.113.5"]);
    assert.equal(quotaQueries.length, 2);
    assert.deepEqual(await response.json(), { found: false, product: null });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("invalid barcode is rejected before rate limiting or upstream access", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    throw new Error("Upstream must not be called.");
  };

  try {
    const { env, rateKeys } = makeEnv();
    const response = await worker.fetch(makeRequest("/v1/barcode/not-a-barcode"), env);

    assert.equal(response.status, 400);
    assert.deepEqual(rateKeys, []);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("rate limit blocks upstream calls", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    throw new Error("Upstream must not be called.");
  };

  try {
    const { env } = makeEnv({ allowed: false });
    const response = await worker.fetch(makeRequest(), env);

    assert.equal(response.status, 429);
    assert.equal(response.headers.get("Retry-After"), "60");
    assert.deepEqual(await response.json(), { error: "rate_limited" });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("global rolling quota blocks upstream calls", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    throw new Error("Upstream must not be called.");
  };

  try {
    const { env } = makeEnv({ quotaAvailable: false });
    const response = await worker.fetch(makeRequest(), env);

    assert.equal(response.status, 429);
    assert.deepEqual(await response.json(), { error: "daily_quota_exceeded" });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("quota store failure fails closed", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    throw new Error("Upstream must not be called.");
  };

  try {
    const { env } = makeEnv({ quotaStoreAvailable: false });
    const response = await worker.fetch(makeRequest(), env);

    assert.equal(response.status, 503);
    assert.deepEqual(await response.json(), { error: "quota_store_unavailable" });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("missing server secret fails closed without an upstream request", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    throw new Error("Upstream must not be called.");
  };

  try {
    const { env } = makeEnv({ apiKey: "" });
    const response = await worker.fetch(makeRequest(), env);

    assert.equal(response.status, 503);
    assert.deepEqual(await response.json(), { error: "upstream_not_configured" });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("upstream authorization errors never expose response details", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () =>
    new Response("sensitive upstream detail", { status: 401 });

  try {
    const { env } = makeEnv();
    const response = await worker.fetch(makeRequest(), env);
    const body = await response.text();

    assert.equal(response.status, 401);
    assert.equal(body, JSON.stringify({ error: "upstream_http_401" }));
    assert.equal(body.includes(TEST_KEY), false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
