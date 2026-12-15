import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { test } from "node:test";
import { PGlite } from "../../build/trial-postgres/package/dist/index.js";
import { handler } from "../functions/delivery-license/handler.mjs";

test("trial registration, restore, extension, pause, resume, transfer and database grants", async () => {
  const db = await PGlite.create();
  try {
    await db.exec("create role anon; create role authenticated; create role service_role bypassrls;"
      + "create schema auth; create table auth.users (id uuid primary key);");
    const sql = new URL("../migrations/202612150001_delivery_licenses.sql", import.meta.url);
    await db.exec(await readFile(sql, "utf8"));
    const admin = crypto.randomUUID(), outsider = crypto.randomUUID();
    await db.query("insert into auth.users(id) values ($1),($2)", [admin, outsider]);
    await db.query("insert into public.delivery_license_admins values ($1)", [admin]);
    await db.exec("set role anon");
    await assert.rejects(db.query("select * from public.delivery_license_accounts"), /permission denied/);
    await assert.rejects(db.query("select public.delivery_trial_check('AAAAAAAAAAAAAAAA',null)"), /permission denied/);
    await db.exec("set role service_role");

    const functions = {
      delivery_trial_check: ["p_device", "p_alias"],
      delivery_license_overview: ["p_query", "p_offset"],
      delivery_license_change: ["p_actor", "p_id", "p_action", "p_value", "p_request"],
    };
    const backend = {
      rpc: async (name, data) => {
        const args = functions[name];
        const placeholders = args.map((_, index) => "$" + (index + 1)).join(",");
        const result = await db.query("select public." + name + "(" + placeholders + ") as result",
          args.map(key => data[key]));
        return result.rows[0].result;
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
    const request = handler({ backend, signingKey: async () => keys.privateKey, adminOrigin: "https://admin.example.invalid" });
    const post = (name, data, extra = {}) => request(new Request("https://project.example.invalid/delivery-license/" + name,
      { method: "POST", headers: extra, body: JSON.stringify(data) }));
    const auth = { Authorization: "Bearer demo-admin", Origin: "https://admin.example.invalid" };
    const readGrant = async (device, alias) => {
      const response = await post("check", { device, alias });
      assert.equal(response.status, 200);
      const { grant } = await response.json();
      const [claim, signature] = grant.split(".").map(part => Buffer.from(part, "base64url"));
      assert.ok(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", keys.publicKey, signature, claim));
      const [version, boundTo, state, expiry, issued, offlineUntil] = claim.toString().split("\n");
      assert.equal(version, "1");
      assert.equal(boundTo, device);
      return { state, expiry: +expiry, issued: +issued, offlineUntil: +offlineUntil };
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
    assert.equal(overview.total, 1);
    assert.equal(overview.active, 1);
    assert.equal(overview.rows[0].alias, "가상 기사");
    const id = Number(overview.rows[0].id);
    const change = (action, value = "", uuid = crypto.randomUUID()) => post("change", { id, action, value, request: uuid }, auth);
    const replay = crypto.randomUUID();
    assert.equal((await change("extend", "30", replay)).status, 200);
    assert.equal((await change("extend", "30", replay)).status, 200);
    assert.equal((await readGrant(device)).expiry, first.expiry+30*86400000);
    assert.equal((await change("pause")).status, 200);
    const stopped = await readGrant(device);
    assert.equal(stopped.state, "paused");
    assert.equal(stopped.offlineUntil, stopped.issued);
    assert.equal((await change("resume")).status, 200);
    assert.equal((await readGrant(device)).state, "active");
    assert.equal((await change("transfer", next)).status, 200);
    assert.equal((await readGrant(device, "재등록 시도")).state, "transferred");
    assert.equal((await readGrant(next)).expiry, first.expiry+30*86400000);
    await db.query("update public.delivery_license_accounts set expires_at = now()-interval '1 second'");
    assert.equal((await readGrant(next)).state, "expired");
    assert.equal((await change("extend", "5")).status, 200);
    assert.equal((await readGrant(next)).state, "active");
    const history = await (await post("history", { id }, auth)).json();
    assert.equal(history.length, 5);
  } finally {
    await db.close();
  }
});
