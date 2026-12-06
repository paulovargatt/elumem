// Push test
// =========
// `bun test --isolate Push.test.ts`. FCM against a fake Google (Push.fetch):
// the JWT (RS256, verified with the pair's public key, its claims); one
// OAuth exchange for many sends, and for refreshes asked at once; the
// message per style (data values strings only, the body cut on a code
// point); tokens FCM no longer knows deleted, the rest kept; a 401
// retried once with a new access token; fcm() never throwing nor leaving
// a rejection. Then the routes on a cloud.db opened as the server opens
// it: /api/push with JSON (FCM, and APNs into upstream's table), a text
// body left to upstream unread, signed out left to upstream's 401,
// /api/push/off, sign-out dropping the tokens, another user's live token
// kept from a second user (409), /api/push/config picking
// the client by package, and the files checked together.

import { afterAll, expect, test } from "bun:test";
import * as crypto from "node:crypto";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-push-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";

const { Cloud } = await import("./Cloud.ts");
const { Push } = await import("./Push.ts");
const { Settings } = await import("./Settings.ts");
const { Access } = await import("./Access.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);
const db = cloud.db;

afterAll(() => {
  db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

// Fixtures
// ========

const SITE = "http://127.0.0.1";
const PAIR = crypto.generateKeyPairSync("rsa", { modulusLength: 2048, privateKeyEncoding: { type: "pkcs8", format: "pem" }, publicKeyEncoding: { type: "spki", format: "pem" } });
const TOKEN_URI = "https://oauth2.test/token";
const ACCOUNT = { type: "service_account", project_id: "elumem-test", private_key_id: "kid-123", private_key: PAIR.privateKey, client_email: "fcm@elumem-test.iam.gserviceaccount.com", token_uri: TOKEN_URI };
const SA = JSON.stringify(ACCOUNT);
const GS = JSON.stringify({
  project_info : { project_number: "123456789", project_id: "elumem-test", storage_bucket: "elumem-test.appspot.com" },
  client       : [
    { client_info: { mobilesdk_app_id: "1:123456789:android:other", android_client_info: { package_name: "com.example.other" } }, api_key: [{ current_key: "AIza-other" }] },
    { client_info: { mobilesdk_app_id: "1:123456789:android:elumem", android_client_info: { package_name: "com.paulo.elumem" } }, api_key: [{ current_key: "AIza-elumem" }] },
  ],
});
const SEND = "https://fcm.googleapis.com/v1/projects/elumem-test/messages:send";

// a registration token as FCM makes them (≥ 100 chars)
function fcm_token(tag: string): string {
  return "APA91b" + "x".repeat(140) + "_" + tag.padStart(8, "0");
}

// Google, faked: each call kept; FCM answers per token as `answers` says
type Call = { url: string; init: any };
const calls: Call[] = [];
let answers: Record<string, Array<{ status: number; body?: unknown }>> = {};
let oauth_n = 0;

Push.fetch = (async (url: any, init: any) => {
  calls.push({ url: String(url), init });
  if (String(url) === TOKEN_URI) {
    oauth_n += 1;
    await Bun.sleep(5);
    return Response.json({ access_token: "at-" + oauth_n, expires_in: 3599, token_type: "Bearer" });
  }
  const msg = JSON.parse(init.body).message;
  const next = answers[msg.token]?.shift() ?? { status: 200, body: { name: "projects/elumem-test/messages/1" } };
  return Response.json(next.body ?? {}, { status: next.status });
}) as any;

function reset(): void {
  calls.length = 0;
  answers = {};
  oauth_n = 0;
  Push.forget();
}

function sends(): Call[] {
  return calls.filter((c) => c.url === SEND);
}

// a member signed in, its session's token
function signed(login: string): { id: string; token: string } {
  const m = Access.create(cloud, { login });
  if ("error" in m) {
    throw new Error(m.error);
  }
  return { id: m.id, token: Cloud.session(cloud, { id: m.id, name: login }) };
}

function register(user: string, token: string, session = "s-" + user): void {
  db.query("insert or replace into fcm_tokens (token, session, user, created, seen) values (?, ?, ?, 1, 1)").run(token, session, user);
}

function tokens(user: string): string[] {
  return (db.query("select token from fcm_tokens where user = ? order by token").all(user) as any[]).map((r) => r.token);
}

expect(Settings.set({ "fcm.service_account": SA, "fcm.google_services": GS }, "test")).toBeNull();

// Sending
// =======

test("the JWT: RS256 by the service account's key, FCM's scope, an hour", () => {
  const now = Date.UTC(2026, 11, 6, 12);
  const jwt = Push.jwt(ACCOUNT, now);
  const [head, claims, sig] = jwt.split(".");
  expect(JSON.parse(Buffer.from(head, "base64url").toString())).toEqual({ alg: "RS256", typ: "JWT", kid: "kid-123" });
  expect(JSON.parse(Buffer.from(claims, "base64url").toString())).toEqual({
    iss: ACCOUNT.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging", aud: TOKEN_URI, iat: now / 1000, exp: now / 1000 + 3600,
  });
  expect(crypto.verify("RSA-SHA256", Buffer.from(head + "." + claims), PAIR.publicKey, Buffer.from(sig, "base64url"))).toBe(true);
  const other = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 }).publicKey;
  expect(crypto.verify("RSA-SHA256", Buffer.from(head + "." + claims), other, Buffer.from(sig, "base64url"))).toBe(false);
});

test("one OAuth exchange for many sends, and for refreshes asked at once", async () => {
  reset();
  register("10", fcm_token("a"));
  register("10", fcm_token("b"));
  const first = await Push.send(cloud, "10", "Elumem", "oi");
  expect(first).toEqual([
    { token: "…" + fcm_token("a").slice(-8), ok: true, status: 200 },
    { token: "…" + fcm_token("b").slice(-8), ok: true, status: 200 },
  ]);
  await Push.send(cloud, "10", "Elumem", "de novo");
  expect(oauth_n).toBe(1);
  expect(sends().length).toBe(4);
  expect(sends().every((c) => c.init.headers.authorization === "Bearer at-1")).toBe(true);
  // the exchange: a form with the JWT
  const ask = calls.find((c) => c.url === TOKEN_URI)!;
  expect(ask.init.headers["content-type"]).toBe("application/x-www-form-urlencoded");
  const form = new URLSearchParams(ask.init.body);
  expect(form.get("grant_type")).toBe("urn:ietf:params:oauth:grant-type:jwt-bearer");
  expect(form.get("assertion")?.split(".").length).toBe(3);
  expect(ask.init.signal).toBeInstanceOf(AbortSignal);

  Push.forget();
  await Promise.all([Push.send(cloud, "10", "Elumem", "x"), Push.send(cloud, "10", "Elumem", "y")]);
  expect(oauth_n).toBe(2);
  expect(await Push.send(cloud, "nobody", "Elumem", "x")).toEqual([]);
  db.query("delete from fcm_tokens").run();
});

test("the message per style: strings only, the body cut on a code point", async () => {
  reset();
  register("11", fcm_token("c"));
  const long = "  linha um\n\n\tlinha   dois " + "€𝄞a".repeat(400);
  Settings.set({ "fcm.style": "notification" }, "test");
  await Push.send(cloud, "11", "Elumem", long);
  const msg = JSON.parse(sends()[0].init.body).message;
  expect(msg.token).toBe(fcm_token("c"));
  expect(msg.notification.title).toBe("Elumem");
  expect(msg.android).toEqual({ priority: "HIGH", ttl: "86400s", collapse_key: "elumem", notification: { channel_id: "replies", tag: "elumem-chat", click_action: "OPEN_CHAT" } });
  expect(Object.keys(msg.data).sort()).toEqual(["at", "body", "title", "type"]);
  expect(Object.values(msg.data).every((v) => typeof v === "string")).toBe(true);
  expect(msg.data.type).toBe("reply");
  expect(msg.data.body).toBe(msg.notification.body);
  const body: string = msg.data.body;
  expect(body.startsWith("linha um linha dois €𝄞a")).toBe(true);
  expect(body.endsWith("…")).toBe(true);
  expect(Buffer.byteLength(body)).toBeLessThanOrEqual(1000);
  expect(Buffer.byteLength(body)).toBeGreaterThan(990);
  expect(body).not.toContain("�");
  expect(long.replace(/\s+/g, " ").trim().startsWith(body.slice(0, -1))).toBe(true);
  expect(Buffer.byteLength(sends()[0].init.body)).toBeLessThan(4096);
  expect(Push.cut(" curto\n")).toBe("curto");
  expect(Push.cut("a".repeat(1000))).toBe("a".repeat(1000));
  expect(Push.cut("a".repeat(1001))).toBe("a".repeat(997) + "…");

  Settings.set({ "fcm.style": "data" }, "test");
  await Push.send(cloud, "11", "Elumem", "só dados");
  const data = JSON.parse(sends()[1].init.body).message;
  expect(data.notification).toBeUndefined();
  expect(data.android).toEqual({ priority: "HIGH", ttl: "86400s", collapse_key: "elumem" });
  expect(data.data.body).toBe("só dados");
  Settings.set({ "fcm.style": null }, "test");
  db.query("delete from fcm_tokens").run();
});

test("tokens FCM no longer knows are deleted; the rest kept and logged", async () => {
  reset();
  const fcm_error = (status: number, code: string | null, message = "x", extra: object[] = []) => ({
    status,
    body: { error: { code: status, message, status: code === "UNREGISTERED" ? "NOT_FOUND" : code ?? "UNKNOWN", details: [...(code ? [{ "@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", errorCode: code }] : []), ...extra] } },
  });
  const cases: Array<[string, any, boolean]> = [
    ["unreg", fcm_error(404, "UNREGISTERED", "Requested entity was not found."), true],
    ["notfound", { status: 404, body: {} }, true],
    ["mismatch", fcm_error(403, "SENDER_ID_MISMATCH", "SenderId mismatch"), true],
    ["invalid", fcm_error(400, "INVALID_ARGUMENT", "The registration token is not a valid FCM registration token", [{ "@type": "type.googleapis.com/google.rpc.BadRequest", fieldViolations: [{ field: "message.token", description: "Invalid registration token" }] }]), true],
    ["badbody", fcm_error(400, "INVALID_ARGUMENT", "Invalid value at 'message.data[0].value'"), false],
    ["quota", fcm_error(429, "QUOTA_EXCEEDED", "Quota exceeded."), false],
    ["down", fcm_error(503, "UNAVAILABLE", "The service is unavailable."), false],
  ];
  for (const [tag, answer] of cases) {
    register("12", fcm_token(tag));
    answers[fcm_token(tag)] = [answer];
  }
  const logged: string[] = [];
  const error = console.error;
  console.error = (...a: any[]) => logged.push(a.join(" "));
  try {
    const results = await Push.send(cloud, "12", "Elumem", "oi");
    expect(results.every((r) => !r.ok)).toBe(true);
    expect(results.find((r) => r.token === "…" + fcm_token("quota").slice(-8))).toMatchObject({ status: 429, error: "Quota exceeded." });
  } finally {
    console.error = error;
  }
  const kept = cases.filter(([, , gone]) => !gone).map(([tag]) => fcm_token(tag)).sort();
  expect(tokens("12")).toEqual(kept);
  expect(logged.length).toBe(3);
  db.query("delete from fcm_tokens").run();
});

test("a 401 retries once with a new access token", async () => {
  reset();
  register("13", fcm_token("r"));
  answers[fcm_token("r")] = [{ status: 401, body: { error: { message: "Request had invalid authentication credentials." } } }];
  expect(await Push.send(cloud, "13", "Elumem", "oi")).toEqual([{ token: "…" + fcm_token("r").slice(-8), ok: true, status: 200 }]);
  expect(oauth_n).toBe(2);
  expect(sends().map((c) => c.init.headers.authorization)).toEqual(["Bearer at-1", "Bearer at-2"]);

  // twice: given up after one retry, the token kept
  reset();
  answers[fcm_token("r")] = [{ status: 401, body: {} }, { status: 401, body: {} }, { status: 200 }];
  const error = console.error;
  console.error = () => {};
  try {
    expect(await Push.send(cloud, "13", "Elumem", "oi")).toEqual([{ token: "…" + fcm_token("r").slice(-8), ok: false, status: 401, error: "HTTP 401" }]);
  } finally {
    console.error = error;
  }
  expect(sends().length).toBe(2);
  expect(tokens("13")).toEqual([fcm_token("r")]);
  db.query("delete from fcm_tokens").run();
});

test("fcm(): fire and forget; a network failing is logged, never thrown nor left unowned", async () => {
  reset();
  register("14", fcm_token("f"));
  const real = Push.fetch;
  const logged: string[] = [];
  const error = console.error;
  console.error = (...a: any[]) => logged.push(a.join(" "));
  let unowned = 0;
  const on = () => (unowned += 1);
  process.on("unhandledRejection", on);
  try {
    Push.fetch = (async () => {
      throw new Error("rede fora");
    }) as any;
    expect(Push.fcm(cloud, "14", "oi")).toBeUndefined();
    await Bun.sleep(30);
    expect(logged.some((l) => l.includes("rede fora"))).toBe(true);
    // not configured: nothing sent, nothing logged
    Push.fetch = real;
    Settings.set({ "fcm.service_account": null }, "test");
    logged.length = 0;
    calls.length = 0;
    Push.fcm(cloud, "14", "oi");
    await Bun.sleep(10);
    expect(calls.length).toBe(0);
    expect(logged).toEqual([]);
    expect(await Push.send(cloud, "14", "Elumem", "oi")).toEqual([{ token: "…" + fcm_token("f").slice(-8), ok: false, status: 0, error: "Push não configurado." }]);
    // a broken db handle: still no throw
    expect(Push.fcm({ db: null as any }, "14", "oi")).toBeUndefined();
  } finally {
    Push.fetch = real;
    console.error = error;
    process.off("unhandledRejection", on);
    Settings.set({ "fcm.service_account": SA }, "test");
  }
  expect(unowned).toBe(0);
  db.query("delete from fcm_tokens").run();
});

// Routes
// ======

test("/api/push: FCM and APNs by JSON, text left to upstream unread, signed out to its 401", async () => {
  const { id, token } = signed("push@x.com");
  const auth = { authorization: "Bearer " + token, "content-type": "application/json" };
  const session = Cloud.hash(token);
  const json = (body: unknown, headers: Record<string, string> = auth) => new Request(SITE + "/api/push", { method: "POST", headers, body: JSON.stringify(body) });

  const ok = (await Cloud.http(cloud, json({ platform: "fcm", token: fcm_token("p") })))!;
  expect(await ok.json()).toEqual({ ok: true });
  expect(db.query("select session, user from fcm_tokens where token = ?").get(fcm_token("p"))).toEqual({ session, user: id });
  // again (a refresh): one row
  await Cloud.http(cloud, json({ platform: "fcm", token: fcm_token("p") }));
  expect(tokens(id)).toEqual([fcm_token("p")]);

  const bad = (await Cloud.http(cloud, json({ platform: "fcm", token: "short" })))!;
  expect(bad.status).toBe(400);
  expect(await bad.json()).toEqual({ error: "Token de push inválido." });
  expect((await Cloud.http(cloud, json({ platform: "fcm", token: fcm_token("p") + " bad" })))!.status).toBe(400);
  expect((await Cloud.http(cloud, json({ platform: "other", token: fcm_token("p") })))!.status).toBe(400);

  // APNs by JSON: upstream's table, named columns
  const hex = "ab".repeat(32);
  expect((await Cloud.http(cloud, json({ platform: "apns", token: hex })))!.status).toBe(200);
  expect(db.query("select session, user from pushes where token = ?").get(hex)).toEqual({ session, user: id });

  // a text body: Push.http leaves it, unread; upstream stores it
  const text = new Request(SITE + "/api/push", { method: "POST", headers: { authorization: "Bearer " + token, "content-type": "text/plain" }, body: "cd".repeat(32) });
  expect(await Push.http(cloud, text, { id, name: "push@x.com" })).toBeNull();
  expect(text.bodyUsed).toBe(false);
  const up = (await Cloud.http(cloud, text))!;
  expect(await up.json()).toEqual({ ok: true });
  expect(db.query("select user from pushes where token = ?").get("cd".repeat(32))).toEqual({ user: id });

  // signed out: left to upstream (whose gate answers 401)
  const out = json({ platform: "fcm", token: fcm_token("q") }, { "content-type": "application/json" });
  expect(await Push.http(cloud, out, null)).toBeNull();
  expect(await Cloud.http(cloud, out)).toBeNull();
  expect(db.query("select 1 from fcm_tokens where token = ?").get(fcm_token("q"))).toBeNull();

  // off: only one's own
  const other = signed("other@x.com");
  const off = (who: string, t: string) => new Request(SITE + "/api/push/off", { method: "POST", headers: { authorization: "Bearer " + who, "content-type": "application/json" }, body: JSON.stringify({ token: t }) });
  expect(await (await Cloud.http(cloud, off(other.token, fcm_token("p"))))!.json()).toEqual({ ok: true });
  expect(tokens(id)).toEqual([fcm_token("p")]);
  await Cloud.http(cloud, off(token, fcm_token("p")));
  expect(tokens(id)).toEqual([]);

  // sign-out drops the session's tokens (trigger)
  await Cloud.http(cloud, json({ platform: "fcm", token: fcm_token("p") }));
  expect(tokens(id)).toEqual([fcm_token("p")]);
  const logout = await Cloud.http(cloud, new Request(SITE + "/api/logout", { method: "POST", headers: { authorization: "Bearer " + token } }));
  expect(logout?.status).toBe(204);
  expect(tokens(id)).toEqual([]);
  expect(db.query("select 1 from pushes where session = ?").get(session)).toBeNull();
});

test("/api/push: another user's live token stays theirs; their own session, or none, lets it move", async () => {
  const alice = signed("alice@x.com");
  const bob = signed("bob@x.com");
  const reg = (who: { token: string }) => Cloud.http(cloud, new Request(SITE + "/api/push", { method: "POST", headers: { authorization: "Bearer " + who.token, "content-type": "application/json" }, body: JSON.stringify({ token: fcm_token("ab") }) }));
  const row = () => db.query("select session, user from fcm_tokens where token = ?").get(fcm_token("ab"));
  expect((await reg(alice))!.status).toBe(200);
  // bob posts the token alice's phone holds: refused, alice keeps it
  const taken = (await reg(bob))!;
  expect(taken.status).toBe(409);
  expect(await taken.json()).toEqual({ error: "Este aparelho já recebe as notificações de outro usuário." });
  expect(row()).toEqual({ session: Cloud.hash(alice.token), user: alice.id });
  // alice again from a new session (signed in anew): hers, moved to it
  const again = { token: Cloud.session(cloud, { id: alice.id, name: "alice@x.com" }) };
  expect((await reg(again))!.status).toBe(200);
  expect(row()).toEqual({ session: Cloud.hash(again.token), user: alice.id });
  // the phone handed on: alice signs out (the trigger lets it go), bob takes it
  await Cloud.http(cloud, new Request(SITE + "/api/logout", { method: "POST", headers: { authorization: "Bearer " + again.token } }));
  expect((await reg(bob))!.status).toBe(200);
  expect(row()).toEqual({ session: Cloud.hash(bob.token), user: bob.id });
  // a row left by a session gone some other way moves too
  db.query("update fcm_tokens set session = 'gone', user = ? where token = ?").run(alice.id, fcm_token("ab"));
  expect((await reg(bob))!.status).toBe(200);
  expect(row()).toEqual({ session: Cloud.hash(bob.token), user: bob.id });
  db.query("delete from fcm_tokens where token = ?").run(fcm_token("ab"));
});

test("/api/push/config: the client picked by package (else the first); 404 when unset", async () => {
  const get = async () => (await Cloud.http(cloud, new Request(SITE + "/api/push/config")))!;
  const version = new Bun.CryptoHasher("sha256").update(GS).digest("hex").slice(0, 12);
  expect(await (await get()).json()).toEqual({ projectId: "elumem-test", gcmSenderId: "123456789", applicationId: "1:123456789:android:elumem", apiKey: "AIza-elumem", storageBucket: "elumem-test.appspot.com", version });
  Settings.set({ "fcm.package": "com.nobody.app" }, "test");
  expect((await (await get()).json()).applicationId).toBe("1:123456789:android:other");
  Settings.set({ "fcm.package": null, "fcm.google_services": null }, "test");
  const none = await get();
  expect(none.status).toBe(404);
  expect(await none.json()).toEqual({ error: "Push não configurado." });
  Settings.set({ "fcm.google_services": GS }, "test");
  expect((await get()).status).toBe(200);
});

test("check and status: the files alone and together", () => {
  expect(Push.check()).toEqual({ ok: true, errors: [], project: "elumem-test", packages: ["com.example.other", "com.paulo.elumem"] });
  expect(Push.check("", "", "")).toEqual({ ok: true, errors: [], project: null, packages: [] });
  const other = JSON.stringify({ ...ACCOUNT, project_id: "outro-projeto" });
  expect(Push.check(other).errors).toEqual(["Os dois arquivos são de projetos Firebase diferentes (outro-projeto ≠ elumem-test)."]);
  expect(Push.check(undefined, undefined, "com.x.y").errors[0]).toContain("com.x.y");
  expect(Push.check("{").errors).toEqual(["A conta de serviço não é um JSON válido."]);
  expect(Push.check(JSON.stringify({ ...ACCOUNT, private_key: "nope" })).errors).toEqual(["A chave privada da conta de serviço não pôde ser lida."]);
  expect(Push.check(JSON.stringify({ ...ACCOUNT, client_email: undefined })).errors).toEqual(["Falta client_email na conta de serviço."]);
  expect(Push.check(undefined, JSON.stringify({ project_info: {} })).ok).toBe(false);

  register("15", fcm_token("s"));
  const s = Push.status(cloud);
  expect(s).toEqual({ configured: true, project: "elumem-test", client_email: ACCOUNT.client_email, package: "com.paulo.elumem", style: "data", tokens: 1, users: 1, problems: [] });
  expect(JSON.stringify(s)).not.toContain("PRIVATE KEY");
  Settings.set({ "fcm.service_account": null }, "test");
  expect(Push.status(cloud)).toMatchObject({ configured: false, client_email: null, problems: ["Falta a conta de serviço (service-account.json)."] });
  Settings.set({ "fcm.service_account": SA }, "test");
  db.query("delete from fcm_tokens").run();
});
