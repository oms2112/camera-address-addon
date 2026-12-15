const DEVICE = /^[A-Za-z0-9_-]{16}$/;
const REQUEST = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const STATES = new Set(["active", "paused", "expired", "transferred", "unregistered"]);
const MAX_OFFLINE = 12 * 60 * 60_000;

function encoded(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

async function grant(key, device, state, expiry, issued) {
  const offlineUntil = state === "active" ? Math.min(expiry, issued + MAX_OFFLINE) : issued;
  const payload = new TextEncoder().encode(["1", device, state, expiry, issued, offlineUntil].join("\n"));
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, payload);
  return encoded(payload) + "." + encoded(new Uint8Array(signature));
}

export function handler({ backend, signingKey, adminOrigin, now = Date.now }) {
  return async (req) => {
    const origin = req.headers.get("Origin");
    const path = new URL(req.url).pathname.split("/").filter(Boolean).at(-1);
    const headers = { "Cache-Control": "no-store", "Vary": "Origin" };
    if (origin && origin === adminOrigin) {
      headers["Access-Control-Allow-Origin"] = origin;
      headers["Access-Control-Allow-Methods"] = "POST, OPTIONS";
      headers["Access-Control-Allow-Headers"] = "authorization, content-type";
    }
    const json = (value, status = 200) => Response.json(value, { status, headers });
    const error = (status, message) => json({ message }, status);
    if (origin && origin !== adminOrigin) return error(403, "허용되지 않은 접속 주소입니다.");
    if (req.method === "OPTIONS") return new Response(null, { status: 204, headers });
    if (req.method !== "POST") return error(405, "지원하지 않는 요청입니다.");
    let body;
    try {
      const reader = req.body?.getReader();
      if (!reader) return error(400, "요청을 확인해 주세요.");
      let length = 0;
      const chunks = [];
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        length += value.length;
        if (length > 4096) {
          await reader.cancel();
          return error(413, "입력값이 너무 깁니다.");
        }
        chunks.push(value);
      }
      body = JSON.parse(await new Blob(chunks).text());
      if (!body || typeof body !== "object") return error(400, "요청을 확인해 주세요.");
    } catch {
      return error(400, "요청을 확인해 주세요.");
    }
    try {
      if (path === "check") {
        const { device, alias = null } = body;
        if (typeof device !== "string" || !DEVICE.test(device) ||
            (alias !== null && (typeof alias !== "string" || alias.trim().length < 1 || alias.trim().length > 60))) {
          return error(400, "기기번호와 이름을 확인해 주세요.");
        }
        const result = await backend.rpc("delivery_trial_check", { p_device: device, p_alias: alias?.trim() ?? null });
        if (!STATES.has(result.state) || !Number.isSafeInteger(result.expiry) || result.expiry < 0) {
          return error(503, "등록 상태를 확인하지 못했습니다.");
        }
        const issued = now();
        const state = result.state === "active" && result.expiry <= issued ? "expired" : result.state;
        return json({ grant: await grant(await signingKey(), device, state, result.expiry, issued) });
      }
      if (path === "login") {
        if (typeof body.email !== "string" || typeof body.password !== "string") return error(400, "로그인 정보를 확인해 주세요.");
        const session = await backend.login(body.email, body.password);
        if (!session || !await backend.isAdmin(session.user.id)) return error(403, "관리자 계정을 확인해 주세요.");
        return json({ token: session.access_token });
      }
      if (!["overview", "change", "history"].includes(path)) return error(404, "찾을 수 없습니다.");
      const user = await backend.user(req.headers.get("Authorization"));
      if (!user || !await backend.isAdmin(user.id)) return error(403, "관리자 로그인이 필요합니다.");
      if (path === "overview") {
        const query = typeof body.query === "string" ? body.query.slice(0, 60).trim() : "";
        const offset = Number.isInteger(body.offset) && body.offset >= 0 && body.offset <= 100_000 ? body.offset : 0;
        return json(await backend.rpc("delivery_license_overview", { p_query: query, p_offset: offset }));
      }
      if (!Number.isSafeInteger(body.id) || body.id < 1) return error(400, "사용자를 선택해 주세요.");
      if (path === "history") return json(await backend.history(body.id));
      if (typeof body.request !== "string" || !REQUEST.test(body.request) ||
          !["extend", "pause", "resume", "alias", "transfer"].includes(body.action) || typeof body.value !== "string") {
        return error(400, "변경 항목을 확인해 주세요.");
      }
      if ((body.action === "extend" && !["5", "30", "90", "365"].includes(body.value)) ||
          (body.action === "transfer" && !DEVICE.test(body.value)) ||
          (body.action === "alias" && (body.value.trim().length < 1 || body.value.trim().length > 60))) {
        return error(400, "변경할 기간, 이름 또는 기기번호를 확인해 주세요.");
      }
      await backend.rpc("delivery_license_change", {
        p_actor: user.id, p_id: body.id, p_action: body.action, p_value: body.value.trim(), p_request: body.request,
      });
      return json({ saved: true });
    } catch (failure) {
      if (failure?.status === 400 || failure?.status === 409) return error(409, "저장하지 못했습니다. 기기 등록과 현재 이용 상태를 확인해 주세요.");
      return error(503, "서버에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }
  };
}
