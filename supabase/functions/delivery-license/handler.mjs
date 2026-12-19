const DEVICE = /^[A-Za-z0-9_-]{16}$/;
const REQUEST = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const STATES = new Set(["active", "paused", "expired", "transferred", "unregistered"]);
const MAX_OFFLINE = 12 * 60 * 60_000;
const APP_VERSION = /^[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$/;

/** The reported app version is display-only: anything malformed is stored as unknown, never refused. */
function appVersion(body) {
  const name = typeof body.app_version === "string" && APP_VERSION.test(body.app_version) ? body.app_version : null;
  const code = Number.isSafeInteger(body.app_code) && body.app_code >= 1 && body.app_code <= 99_999_999 ? body.app_code : null;
  return { p_app_version: name, p_app_code: name === null ? null : code };
}

function encoded(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

async function signedGrant(key, payload) {
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, payload);
  return encoded(payload) + "." + encoded(new Uint8Array(signature));
}

async function grant(key, device, state, expiry, issued, profile) {
  const offlineUntil = state === "active" ? Math.min(expiry, issued + MAX_OFFLINE) : issued;
  const fields = ["1", device, state, expiry, issued, offlineUntil];
  const alias = typeof profile?.alias === "string" ? profile.alias.replace(/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]+/gu, " ").trim() : "";
  if (alias && [...alias].length <= 60 && typeof profile.number === "string" && /^LP-[0-9]{5,19}$/.test(profile.number)) {
    fields[0] = "2";
    fields.push(profile.number, encoded(new TextEncoder().encode(alias)));
  }
  return signedGrant(key, new TextEncoder().encode(fields.join("\n")));
}

export function handler({ backend, signingKey, verifyOffline, adminOrigin, now = Date.now }) {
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
      if (path === "ack") {
        const { device, grant: proof } = body;
        if (typeof device !== "string" || !DEVICE.test(device) || typeof proof !== "string" ||
            !/^[A-Za-z0-9_-]{1,1024}\.[A-Za-z0-9_-]{1,1024}$/.test(proof)) return error(400, "인증 정보를 확인해 주세요.");
        const payload = proof.split(".")[0];
        let raw, fields;
        try {
          raw = atob(payload.replaceAll("-", "+").replaceAll("_", "/"));
          fields = raw.split("\n");
        }
        catch { return error(400, "인증 정보를 확인해 주세요."); }
        const [v, bound, state, expiryText, issueText] = fields;
        const expiry = +expiryText, issued = +issueText;
        if (!((v === "1" && fields.length === 6) || (v === "2" && fields.length === 8)) ||
            bound !== device || state !== "active" ||
            !Number.isSafeInteger(expiry) || !Number.isSafeInteger(issued) || issued > now() || now()-issued > 300_000)
          return error(400, "확인 시간이 지났거나 인증 정보가 맞지 않습니다.");
        // Match the exact signed payload, even if the displayed name has since changed.
        const expected = await signedGrant(await signingKey(), Uint8Array.from(raw, value => value.charCodeAt(0)));
        let mismatch = proof.length ^ expected.length;
        for (let i = 0; i < expected.length; i++) mismatch |= expected.charCodeAt(i) ^ (proof.charCodeAt(i) || 0);
        if (mismatch !== 0) return error(403, "인증 서명을 확인하지 못했습니다.");
        await backend.rpc("delivery_ack_auth", { p_device: device, p_issued: issued, p_expiry: expiry });
        return json({ saved: true });
      }
      if (path === "check" || path === "migrate") {
        const { device, alias = null } = body;
        if (typeof device !== "string" || !DEVICE.test(device) ||
            (alias !== null && (typeof alias !== "string" || alias.trim().length < 1 || alias.trim().length > 60))) {
          return error(400, "기기번호와 이름을 확인해 주세요.");
        }
        let offlineExpiry = null;
        if (path === "migrate") {
          if (alias === null || typeof body.offline_code !== "string") return error(400, "전환 정보를 확인해 주세요.");
          const expiry = verifyOffline(device, body.offline_code);
          if (expiry <= now()) return error(400, "이 기기의 유효한 오프라인 코드를 확인해 주세요.");
          if (body.use_assigned != null && typeof body.use_assigned !== "boolean")
            return error(400, "기간 적용 방식을 확인해 주세요.");
          offlineExpiry = expiry;
        }
        let result;
        if (body.home_profile === true || path === "migrate") {
          result = await backend.rpc(body.home_profile === true ? "delivery_home_check" : "delivery_device_license", {
            p_device: device, p_alias: alias?.trim() ?? null, p_offline_expiry: offlineExpiry,
            p_use_assigned: offlineExpiry !== null && body.use_assigned === true,
          });
        } else {
          result = await backend.rpc("delivery_trial_check", { p_device: device, p_alias: alias?.trim() ?? null });
        }
        if (!STATES.has(result.state) || !Number.isSafeInteger(result.expiry) || result.expiry < 0) {
          return error(503, "등록 상태를 확인하지 못했습니다.");
        }
        const issued = now();
        const state = result.state === "active" && result.expiry <= issued ? "expired" : result.state;
        const signed = await grant(await signingKey(), device, state, result.expiry, issued, result.profile);
        if (Number.isSafeInteger(result.account))
          await backend.rpc("delivery_record_auth", {
            p_device: device, p_account: result.account, p_issued: issued, p_expiry: result.expiry,
            ...appVersion(body),
          });
        return json({ grant: signed });
      }
      if (path === "login") {
        if (typeof body.email !== "string" || typeof body.password !== "string") return error(400, "로그인 정보를 확인해 주세요.");
        const session = await backend.login(body.email, body.password);
        if (!session || !await backend.isAdmin(session.user.id)) return error(403, "관리자 계정을 확인해 주세요.");
        return json({ token: session.access_token });
      }
      if (!["overview", "change", "history", "provision"].includes(path)) return error(404, "찾을 수 없습니다.");
      const user = await backend.user(req.headers.get("Authorization"));
      if (!user || !await backend.isAdmin(user.id)) return error(403, "관리자 로그인이 필요합니다.");
      if (path === "overview") {
        const query = typeof body.query === "string" ? body.query.slice(0, 60).trim() : "";
        const offset = Number.isInteger(body.offset) && body.offset >= 0 && body.offset <= 100_000 ? body.offset : 0;
        const filter = body.filter ?? "all";
        if (!["all", "active", "trial", "expiring", "expired", "paused", "deleted"].includes(filter))
          return error(400, "상태 필터를 확인해 주세요.");
        return json(await backend.rpc("delivery_license_list", { p_query: query, p_offset: offset, p_filter: filter }));
      }
      if (path === "provision") {
        const { device, alias, expires, request } = body;
        if (typeof device !== "string" || !DEVICE.test(device) || typeof alias !== "string" ||
            alias.trim().length < 1 || alias.trim().length > 60 || !Number.isSafeInteger(expires) ||
            expires <= now() || expires > 253402300799000 || typeof request !== "string" || !REQUEST.test(request))
          return error(400, "기기번호, 별명과 만료일을 확인해 주세요.");
        await backend.rpc("delivery_license_provision", {
          p_actor: user.id, p_device: device, p_alias: alias.trim(), p_expiry: expires, p_request: request,
        });
        return json({ saved: true });
      }
      if (!Number.isSafeInteger(body.id) || body.id < 1) return error(400, "사용자를 선택해 주세요.");
      if (path === "history") return json(await backend.history(body.id));
      if (typeof body.request !== "string" || !REQUEST.test(body.request) ||
          !["extend", "deduct", "expiry", "delete", "reissue", "pause", "resume", "alias", "transfer"].includes(body.action) ||
          typeof body.value !== "string" || (body.expected != null && !Number.isSafeInteger(body.expected))) {
        return error(400, "변경 항목을 확인해 주세요.");
      }
      if ((["extend", "deduct"].includes(body.action) && (!/^[1-9][0-9]{0,3}$/.test(body.value) || +body.value > 3650)) ||
          (body.action === "expiry" && (!/^\d{1,15}$/.test(body.value) || +body.value > 253402300799000)) ||
          (body.action === "transfer" && !DEVICE.test(body.value)) ||
          (body.action === "alias" && (body.value.trim().length < 1 || body.value.trim().length > 60))) {
        return error(400, "변경할 기간, 이름 또는 기기번호를 확인해 주세요.");
      }
      await backend.rpc("delivery_license_manage", {
        p_actor: user.id, p_id: body.id, p_action: body.action, p_value: body.value.trim(), p_request: body.request,
        p_expected: body.expected ?? null,
      });
      return json({ saved: true });
    } catch (failure) {
      if (failure?.status === 400 || failure?.status === 409) return error(409, "저장하지 못했습니다. 기기 등록과 현재 이용 상태를 확인해 주세요.");
      return error(503, "서버에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }
  };
}
