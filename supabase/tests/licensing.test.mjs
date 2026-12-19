import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { test } from "node:test";
import { PGlite } from "../../build/trial-postgres/package/dist/index.js";
import { handler } from "../functions/delivery-license/handler.mjs";
import { verifyOffline } from "../functions/delivery-license/offline-proof.mjs";
import { generateKeyPairSync, sign } from "node:crypto";

test("trial registration, restore, extension, pause, resume, transfer and database grants", async () => {
  const db = await PGlite.create();
  try {
    await db.exec("create role anon; create role authenticated; create role service_role bypassrls;"
      + "create schema auth; create table auth.users (id uuid primary key);");
    const sql = new URL("../migrations/202612150001_delivery_licenses.sql", import.meta.url);
    await db.exec(await readFile(sql, "utf8"));
    // Model an account that existed before the upgrade.
    await db.exec("select public.delivery_trial_check('ZZZZZZZZZZZZZZZZ','기존 기사')");
    const old = (await db.query("select expires_at from public.delivery_license_accounts where alias='기존 기사'")).rows[0];
    await db.exec(await readFile(new URL("../migrations/202612160001_delivery_license_management.sql", import.meta.url), "utf8"));
    await db.exec(await readFile(new URL("../migrations/202612160002_delivery_home_profile.sql", import.meta.url), "utf8"));
    await db.exec(await readFile(new URL("../migrations/202612160003_delivery_number_suffix.sql", import.meta.url), "utf8"));
    await db.exec(await readFile(new URL("../migrations/202612190001_delivery_app_version.sql", import.meta.url), "utf8"));
    const migrated = (await db.query("select * from public.delivery_license_accounts where alias='기존 기사'")).rows[0];
    assert.deepEqual(migrated.expires_at,old.expires_at);
    assert.deepEqual(migrated.first_trial_at,migrated.registered_at);
    const admin = crypto.randomUUID(), outsider = crypto.randomUUID();
    await db.query("insert into auth.users(id) values ($1),($2)", [admin, outsider]);
    await db.query("insert into public.delivery_license_admins values ($1)", [admin]);
    await db.exec("set role anon");
    await assert.rejects(db.query("select * from public.delivery_license_accounts"), /permission denied/);
    await assert.rejects(db.query("select public.delivery_trial_check('AAAAAAAAAAAAAAAA',null)"), /permission denied/);
    await assert.rejects(db.query("select public.delivery_license_list('',0,'all')"), /permission denied/);
    await assert.rejects(db.query("select public.delivery_home_check('ZZZZZZZZZZZZZZZZ',null,null,false)"), /permission denied/);
    await db.exec("set role service_role");

    const functions = {
      delivery_trial_check: ["p_device", "p_alias"],
      delivery_home_check: ["p_device", "p_alias", "p_offline_expiry", "p_use_assigned"],
      delivery_license_list: ["p_query", "p_offset", "p_filter"],
      delivery_license_manage: ["p_actor", "p_id", "p_action", "p_value", "p_request", "p_expected"],
      delivery_device_license: ["p_device", "p_alias", "p_offline_expiry", "p_use_assigned"],
      delivery_record_auth: ["p_device", "p_account", "p_issued", "p_expiry", "p_app_version", "p_app_code"],
      delivery_ack_auth: ["p_device", "p_issued", "p_expiry"],
      delivery_license_provision: ["p_actor", "p_device", "p_alias", "p_expiry", "p_request"],
    };
    const backend = {
      rpc: async (name, data) => {
        const args = functions[name];
        const placeholders = args.map((_, index) => "$" + (index + 1)).join(",");
        try {
          const result = await db.query("select public." + name + "(" + placeholders + ") as result",
            args.map(key => data[key]));
          return result.rows[0].result;
        } catch (failure) {
          throw Object.assign(failure,{status:400});
        }
      },
      login: async (email, password) => password === "demo"
        ? { user: { id: email === "admin@example.invalid" ? admin : outsider }, access_token: "demo-admin" } : null,
      user: async auth => auth === "Bearer demo-admin" ? { id: admin } : null,
      isAdmin: async id => (await db.query("select id from public.delivery_license_admins where id=$1", [id])).rows.length === 1,
      history: async id => (await db.query("select * from public.delivery_license_events where account_id=$1", [id])).rows,
    };
    const keys = await crypto.subtle.generateKey({
      name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256",
    }, true, ["sign", "verify"]);
    const offline = generateKeyPairSync("ec",{ namedCurve:"prime256v1" });
    const request = handler({ backend, signingKey: async () => keys.privateKey,
      verifyOffline: (device,code) => verifyOffline(device,code,offline.publicKey),adminOrigin:"https://admin.example.invalid" });
    const post = (name, data, extra = {}) => request(new Request("https://project.example.invalid/delivery-license/" + name,
      { method: "POST", headers: extra, body: JSON.stringify(data) }));
    const auth = { Authorization: "Bearer demo-admin", Origin: "https://admin.example.invalid" };
    const readGrant = async (device, alias, home = false) => {
      const response = await post("check", { device, alias, home_profile: home });
      assert.equal(response.status, 200);
      const { grant } = await response.json();
      const [claim, signature] = grant.split(".").map(part => Buffer.from(part, "base64url"));
      assert.ok(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", keys.publicKey, signature, claim));
      const [version, boundTo, state, expiry, issued, offlineUntil, number, name] = claim.toString().split("\n");
      assert.ok(version === "1" || version === "2" && home);
      assert.equal(boundTo, device);
      return { state, expiry: +expiry, issued: +issued, offlineUntil: +offlineUntil, grant,
        profile: version === "2" ? { number, name:Buffer.from(name,"base64url").toString("utf8") } : null };
    };

    assert.equal((await post("overview", {})).status, 403);
    assert.equal((await post("login", { email: "other@example.invalid", password: "demo" })).status, 403);
    assert.equal((await post("login", { email: "admin@example.invalid", password: "demo" }, auth)).status, 200);
    assert.equal((await post("overview", {}, { Origin: "https://other.example.invalid" })).status, 403);
    const device = "A".repeat(16), next = "B".repeat(16);
    assert.equal((await readGrant(device)).state, "unregistered");
    const first = await readGrant(device, "가상 기사");
    assert.equal(first.state, "active");
    assert.ok(first.expiry-first.issued > 5*86400000-10_000);
    assert.equal(first.offlineUntil-first.issued, 12*3600000);
    assert.equal((await readGrant(device, "다시 설치")).expiry, first.expiry);
    const overview = await (await post("overview", { query: "가상" }, auth)).json();
    assert.equal(overview.total, 2);
    assert.equal(overview.active, 2);
    assert.equal(overview.trial, 2);
    assert.equal(overview.rows[0].alias, "가상 기사");
    const id = Number(overview.rows[0].id);
    const label = overview.rows[0].label_id;
    assert.equal(first.profile,null);
    const welcome = await readGrant(device,undefined,true);
    assert.deepEqual(welcome.profile,{number:label,name:"가상 기사"});
    assert.equal(welcome.expiry,first.expiry);
    assert.equal((await readGrant("W".repeat(16),undefined,true)).profile,null);
    assert.equal((await post("ack",{device,grant:welcome.grant})).status,200);
    const change = (action, value = "", uuid = crypto.randomUUID()) => post("change", { id, action, value, request: uuid }, auth);
    const replay = crypto.randomUUID();
    assert.equal((await change("extend", "30", replay)).status, 200);
    assert.equal((await change("extend", "30", replay)).status, 200);
    assert.equal((await readGrant(device)).expiry, first.expiry+30*86400000);
    assert.equal((await (await post("overview", {filter:"trial"}, auth)).json()).rows.length,1);
    assert.equal((await change("pause")).status, 200);
    const stopped = await readGrant(device);
    assert.equal(stopped.state, "paused");
    assert.equal(stopped.offlineUntil, stopped.issued);
    assert.equal((await change("resume")).status, 200);
    assert.equal((await readGrant(device)).state, "active");
    assert.equal((await change("transfer", next)).status, 200);
    assert.equal((await readGrant(device, "재등록 시도")).state, "transferred");
    assert.equal((await readGrant(device, undefined, true)).profile,null);
    assert.equal((await readGrant(next)).expiry, first.expiry+30*86400000);
    await db.query("update public.delivery_license_accounts set expires_at = now()-interval '1 second' where id=$1",[id]);
    assert.equal((await readGrant(next)).state, "expired");
    assert.equal((await change("extend", "5")).status, 200);
    assert.equal((await readGrant(next)).state, "active");
    const history = await (await post("history", { id }, auth)).json();
    assert.equal(history.length, 5);
    assert.equal((await change("alias","월곶  택배")).status,200);
    assert.deepEqual((await readGrant(next,undefined,true)).profile,{number:label,name:"월곶  택배"});
    assert.equal((await change("expiry",String(Date.now()-2_000))).status,200);
    const expiredHome = await readGrant(next,undefined,true);
    assert.equal(expiredHome.state,"expired");
    assert.deepEqual(expiredHome.profile,{number:label,name:"월곶  택배"});
    assert.equal((await change("extend","5")).status,200);
    assert.equal((await change("alias","가상 기사")).status,200);

    const preChange = (await (await post("overview", {query:"가상"},auth)).json()).rows[0];
    assert.equal((await change("extend","12")).status,200);
    assert.equal((await post("change",{id,action:"extend",value:"12",request:crypto.randomUUID(),
      expected:Date.parse(preChange.expires_at)},auth)).status,409);
    const beforeRefresh = (await (await post("overview", {query:"가상"},auth)).json()).rows[0];
    assert.equal(beforeRefresh.last_auth_expiry,preChange.last_auth_expiry);
    await new Promise(resolve => setTimeout(resolve,3));
    const received = await readGrant(next);
    assert.equal((await post("ack",{device:next,grant:received.grant+"X"})).status,403);
    assert.equal((await post("ack",{device:next,grant:received.grant})).status,200);
    const afterRefresh = (await (await post("overview", {query:"가상"},auth)).json()).rows[0];
    assert.equal(afterRefresh.last_app_version,null);
    assert.equal(afterRefresh.last_app_code,null);
    const reported = async (extra) => {
      await new Promise(resolve => setTimeout(resolve,3));
      assert.equal((await post("check",{device:next,home_profile:true,...extra})).status,200);
      return (await (await post("overview", {query:"가상"},auth)).json()).rows[0];
    };
    const current = await reported({app_version:"1.4.3",app_code:190});
    assert.equal(current.last_app_version,"1.4.3");
    assert.equal(current.last_app_code,190);
    const malformed = await reported({app_version:"1.4.3-test'; drop",app_code:190});
    assert.equal(malformed.last_app_version,null);
    assert.equal(malformed.last_app_code,null);
    const noCode = await reported({app_version:"1.4.4",app_code:"191"});
    assert.equal(noCode.last_app_version,"1.4.4");
    assert.equal(noCode.last_app_code,null);
    const older = await reported({});
    assert.equal(older.last_app_version,null);
    assert.ok(Date.parse(older.last_auth_at) > Date.parse(current.last_auth_at));
    assert.equal(Date.parse(afterRefresh.last_auth_expiry),Date.parse(afterRefresh.expires_at));
    assert.equal(Date.parse(afterRefresh.last_ack_expiry),Date.parse(afterRefresh.expires_at));
    assert.equal((await change("deduct","2")).status,200);
    assert.equal((await readGrant(next)).expiry,Date.parse(afterRefresh.expires_at)-2*86400000);
    const fixed = Date.now()+45*86400000;
    assert.equal((await change("expiry",String(fixed))).status,200);
    assert.equal((await readGrant(next)).expiry,fixed);
    assert.equal((await change("delete")).status,200);
    assert.equal((await readGrant(next,"삭제 후 중복 등록")).state,"expired");
    assert.equal((await (await post("overview", {filter:"deleted"},auth)).json()).rows[0].id,id);
    assert.equal((await change("reissue")).status,200);
    const reissued=await readGrant(next);
    assert.equal(reissued.state,"active");
    assert.ok(Math.abs(reissued.expiry-reissued.issued-5*86400000)<10_000);
    assert.equal((await (await post("overview", {query:"가상"},auth)).json()).rows[0].first_trial_at,preChange.first_trial_at);

    const offlineDevice="C".repeat(16), suppliedExpiry=Date.now()+130*86400000;
    const proof=Buffer.alloc(21);
    proof[0]=1;
    Buffer.from(offlineDevice,"base64url").copy(proof,1);
    proof.writeBigInt64BE(BigInt(suppliedExpiry),13);
    const offlineCode=Buffer.concat([proof,sign("sha256",proof,offline.privateKey)]).toString("base64url");
    assert.equal((await post("migrate",{device:next,alias:"다른 기기",offline_code:offlineCode})).status,400);
    const tampered=Buffer.from(offlineCode,"base64url");
    tampered[20]^=1;
    assert.equal((await post("migrate",{device:offlineDevice,alias:"위조",offline_code:tampered.toString("base64url")})).status,400);
    assert.equal((await post("migrate",{device:offlineDevice,alias:"지정 전",offline_code:offlineCode,use_assigned:true})).status,409);
    assert.equal((await readGrant(offlineDevice)).state,"unregistered");
    assert.equal((await post("migrate",{device:offlineDevice,alias:"승계 기사",offline_code:offlineCode})).status,200);
    assert.equal((await readGrant(offlineDevice)).expiry,suppliedExpiry);
    const provisioned="D".repeat(16);
    const custom={device:provisioned,alias:"기간 지정",expires:fixed,request:crypto.randomUUID()};
    assert.equal((await post("provision",custom)).status,403);
    assert.equal((await post("provision",custom,auth)).status,200);
    assert.equal((await post("provision",custom,auth)).status,200);
    Buffer.from(provisioned,"base64url").copy(proof,1);
    const offlineAfterProvision=Buffer.concat([proof,sign("sha256",proof,offline.privateKey)]).toString("base64url");
    assert.equal((await post("migrate",{device:provisioned,alias:"지정 적용",offline_code:offlineAfterProvision,use_assigned:true})).status,200);
    assert.equal((await readGrant(provisioned)).expiry,fixed);

    await db.query("update public.delivery_license_accounts set alias='관리자' where id=$1", [id]);
    await db.exec(`insert into public.delivery_license_accounts (id, alias, expires_at, paused)
      overriding system value values
        (12, '김관석', now() + interval '5 days', false),
        (102, '운영관', now() + interval '5 days', true),
        (120, '비교 02', now() + interval '5 days', false)`);
    const search = async (query, filter = "all") => {
      const response = await post("overview", { query, filter }, auth);
      assert.equal(response.status, 200);
      return (await response.json()).rows;
    };
    assert.deepEqual((await search("관")).map(row => row.alias), ["운영관", "김관석", "관리자"]);
    assert.deepEqual((await search("관", "paused")).map(row => row.alias), ["운영관"]);
    assert.deepEqual((await search("2")).map(row => row.label_id), ["LP-00102", "LP-00012", "LP-00002"]);
    assert.deepEqual((await search("02")).map(row => row.label_id), ["LP-00102", "LP-00002"]);
    assert.deepEqual((await search("lp-00012")).map(row => row.label_id), ["LP-00012"]);
  } finally {
    await db.close();
  }
});
