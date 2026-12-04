const SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const UUID = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const enc = new TextEncoder();

function b64url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
const encodeJson = (data) => b64url(enc.encode(JSON.stringify(data)));
const json = (value, status = 200) => new Response(JSON.stringify(value), {
  status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
});

async function matchesSecret(supplied, expected) {
  if (!supplied || !expected || expected.length < 32 ||
      supplied.length > 512 || expected.length > 512) return false;
  const digest = async (text) =>
    new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(text)));
  const [a, b] = await Promise.all([digest(supplied), digest(expected)]);
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

function parseAccount(raw) {
  const account = JSON.parse(raw || "{}");
  if (account.type !== "service_account" ||
      !/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(account.project_id || "") ||
      !/^[a-z0-9._-]+@[a-z0-9.-]+\.iam\.gserviceaccount\.com$/.test(account.client_email || "") ||
      !/^-----BEGIN PRIVATE KEY-----[\s\S]+-----END PRIVATE KEY-----\s*$/.test(account.private_key || "")) {
    throw new Error("Invalid Firebase worker configuration");
  }
  return account;
}

async function googleAssertion(account, when) {
  const keyText = account.private_key.replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "").replace(/\s/g, "");
  const bytes = Uint8Array.from(atob(keyText), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", bytes,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const iat = Math.floor(when / 1000);
  const claims = encodeJson({ iss: account.client_email, scope: SCOPE, aud: TOKEN_URL, iat, exp: iat + 300 });
  const head = encodeJson({ alg: "RS256", typ: "JWT" });
  const body = head + "." + claims;
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, enc.encode(body));
  return body + "." + b64url(new Uint8Array(signature));
}

export function classifyFCM(status, body, retryAfter, when = Date.now()) {
  if (status >= 200 && status < 300) return { result: "sent", seconds: 0 };
  const details = body?.error?.details;
  if (status === 404 && Array.isArray(details) &&
      details.some((entry) => entry?.["@type"] === "type.googleapis.com/google.firebase.fcm.v1.FcmError" &&
        entry.errorCode === "UNREGISTERED")) return { result: "unregistered", seconds: 0 };
  const retryMs = retryAfter && /^\d+$/.test(retryAfter)
    ? Number(retryAfter) * 1000 : Date.parse(retryAfter || "") - when;
  const seconds = Number.isFinite(retryMs) ? Math.max(0, Math.ceil(retryMs / 1000)) : 0;
  if (status === 429) return { result: "retry", seconds: Math.min(1800, Math.max(60, seconds)) };
  if (status >= 500 || [401, 403, 404, 408].includes(status)) {
    // A missing project or sender-id mismatch can be a service configuration problem:
    // never purge an endpoint based on these statuses alone.
    return { result: "retry", seconds: Math.min(1800, seconds) };
  }
  return { result: "cancel", seconds: 0 };
}

export function makeDelivery(token, endpointId, eventId) {
  return {
    message: {
      token,
      // No account, participant, room or text; Android checks its locally active opaque endpoint.
      data: { type: "uniplan_chat", endpointId, eventId },
      android: { priority: "HIGH", ttl: "300s" },
    },
  };
}

export function createHandler(getEnv, fetcher = globalThis.fetch, clock = Date.now) {
  let cachedToken;
  const fetchBounded = (url, init) => fetcher(url, { ...init, signal: AbortSignal.timeout(7000) });
  const fetchAccessToken = async (account) => {
    if (cachedToken?.account === account.client_email && cachedToken.until > clock()) return cachedToken.value;
    const assertion = await googleAssertion(account, clock());
    const response = await fetchBounded(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
    });
    if (!response.ok) throw new Error("Firebase authorization unavailable");
    const { access_token: value, expires_in: expires } = await response.json();
    if (typeof value !== "string" || !value || !Number.isFinite(expires)) {
      throw new Error("Firebase authorization unavailable");
    }
    cachedToken = { account: account.client_email, value, until: clock() + Math.max(0, expires - 60) * 1000 };
    return value;
  };

  return async (request) => {
    if (request.method !== "POST") return json({ ok: false }, 405);
    const bearer = request.headers.get("Authorization");
    if (!await matchesSecret(bearer?.startsWith("Bearer ") ? bearer.slice(7) : undefined,
      getEnv("UNIPLAN_PUSH_CRON_SECRET"))) {
      return json({ ok: false }, 401);
    }
    try {
      const account = parseAccount(getEnv("FCM_SERVICE_ACCOUNT_JSON"));
      const supabaseURL = getEnv("SUPABASE_URL")?.replace(/\/+$/, "");
      const workerKey = getEnv("SUPABASE_SERVICE_ROLE_KEY");
      if (!supabaseURL || !workerKey) return json({ ok: false }, 503);
      const rpc = async (name, input) => {
        const response = await fetchBounded(supabaseURL + "/rest/v1/rpc/" + name, {
          method: "POST",
          headers: { apikey: workerKey, Authorization: "Bearer " + workerKey, "Content-Type": "application/json" },
          body: JSON.stringify(input),
        });
        if (!response.ok) throw new Error("Notification queue unavailable");
        if (name !== "uniplan_push_settle") return response.json();
      };
      // Don't consume delivery attempts when provisioning or OAuth is down.
      const authToken = await fetchAccessToken(account);
      const jobs = await rpc("uniplan_push_claim", {});
      if (!Array.isArray(jobs) || jobs.length > 25) throw new Error("Unexpected queue response");
      const fcmURL = "https://fcm.googleapis.com/v1/projects/" + account.project_id + "/messages:send";
      const counts = { sent: 0, cancelled: 0, retries: 0, workerErrors: 0 };
      const deliver = async ({ id, lease_id: lease }) => {
        try {
          if (!UUID.test(id) || !UUID.test(lease)) throw new Error("Unexpected queue job");
          const [device] = await rpc("uniplan_push_payload", { job: id, lease });
          let outcome = { result: "cancel", seconds: 0 };
          if (device) {
            if (!UUID.test(device.endpoint_id) || typeof device.token !== "string") {
              throw new Error("Unexpected queue payload");
            }
            try {
              const result = await fetchBounded(fcmURL, {
                method: "POST",
                headers: { Authorization: "Bearer " + authToken, "Content-Type": "application/json" },
                body: JSON.stringify(makeDelivery(device.token, device.endpoint_id, id)),
              });
              const detail = result.ok ? null : await result.json().catch(() => null);
              outcome = classifyFCM(result.status, detail, result.headers.get("Retry-After"), clock());
              if (result.status === 401) cachedToken = undefined;
            } catch {
              outcome = { result: "retry", seconds: 0 };
            }
          }
          await rpc("uniplan_push_settle", { job: id, lease, result: outcome.result, retry_seconds: outcome.seconds });
          if (outcome.result === "sent") counts.sent++;
          else if (outcome.result === "retry") counts.retries++;
          else counts.cancelled++;
        } catch {
          // No exception, receipt body, token, or key is ever logged or returned.
          // A future invocation can recover the job after the lease expires.
          counts.workerErrors++;
        }
      };
      for (let start = 0; start < jobs.length; start += 8) {
        await Promise.all(jobs.slice(start, start + 8).map(deliver));
      }
      return json({ ok: !counts.workerErrors, ...counts }, counts.workerErrors ? 503 : 200);
    } catch {
      return json({ ok: false }, 503);
    }
  };
}
