import { handler } from "./handler.mjs";
import { verifyOffline } from "./offline-proof.mjs";

const base = Deno.env.get("SUPABASE_URL") ?? "";
const publishable = projectKey("SUPABASE_PUBLISHABLE_KEYS", "SUPABASE_ANON_KEY");
const service = projectKey("SUPABASE_SECRET_KEYS", "SUPABASE_SERVICE_ROLE_KEY");
const adminOrigin = Deno.env.get("DELIVERY_LICENSE_ADMIN_ORIGIN") ?? "";
let signing: Promise<CryptoKey> | undefined;

function projectKey(current: string, legacy: string): string {
  const configured = JSON.parse(Deno.env.get(current) ?? "{}") as Record<string, string>;
  return configured.default || Deno.env.get(legacy) || "";
}

function signingKey() {
  if (!signing) {
    const value = Deno.env.get("DELIVERY_LICENSE_SIGNING_PKCS8") ?? "";
    signing = crypto.subtle.importKey("pkcs8", Uint8Array.from(atob(value), c => c.charCodeAt(0)),
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  }
  return signing;
}

async function call(path: string, key: string, body?: object, authorization?: string) {
  if (!base || !key) throw new Error("Supabase configuration missing");
  const headers: Record<string, string> = { apikey: key };
  if (authorization) headers.Authorization = authorization;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const response = await fetch(base + path, {
    method: body === undefined ? "GET" : "POST", headers, redirect: "error",
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) throw Object.assign(new Error("Request failed"), { status: response.status });
  return response.status === 204 ? null : await response.json();
}

const database = (path: string, body?: object) => call("/rest/v1/" + path, service, body,
  service.startsWith("sb_secret_") ? undefined : "Bearer " + service);
async function session(path: string, body?: object, authorization?: string) {
  try {
    return await call(path, publishable, body, authorization);
  } catch (failure) {
    const status = (failure as { status?: number }).status;
    if (status === 400 || status === 401 || status === 403) return null;
    throw failure;
  }
}

Deno.serve(handler({
  adminOrigin,
  signingKey,
  verifyOffline,
  backend: {
    rpc: (name: string, body: object) => database("rpc/" + name, body),
    login: (email: string, password: string) => session("/auth/v1/token?grant_type=password", { email, password }),
    user: (authorization: string | null) => authorization?.startsWith("Bearer ")
      ? session("/auth/v1/user", undefined, authorization) : null,
    isAdmin: async (id: string) => (await database("delivery_license_admins?select=id&id=eq." + encodeURIComponent(id))).length === 1,
    history: (id: number) => database("delivery_license_events?select=action,days,expiry_before,expiry_after,recorded_at"
      + "&account_id=eq." + id + "&order=id.desc&limit=30"),
  },
}));
