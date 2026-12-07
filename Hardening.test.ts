// Hardening test
// ==============
// `bun test Hardening.test.ts`. What keeps the public server small to
// attack (deploy/README.md, the audit of 2026-12-06): upstream's sign-in
// routes gone, bodies read whole kept small, an act's body capped by its
// kind, images over PIXELS refused before they are decoded, the headers
// every answer carries, and no internal error shown. One real server
// (Server.ts, its own dir), signed in with the admin's bootstrap code.

import { afterAll, beforeAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";
import * as zlib from "node:zlib";

const PORT = 9491;
const SITE = "http://127.0.0.1:" + PORT;
const DIR  = fs.mkdtempSync(os.tmpdir() + "/elumem-hard-");

// Memory's flushes go to this test's dir (Config reads it once, at import)
process.env.UNII_DIR = DIR + "/local";
fs.mkdirSync(DIR + "/local");
const { Memory } = await import("./Memory.ts");

let proc: Bun.Subprocess<"ignore", "pipe", "inherit">;
let token = "";

beforeAll(async () => {
  proc = Bun.spawn([process.execPath, import.meta.dir + "/Server.ts", String(PORT)], {
    env    : { ...process.env, UNII_DIR: DIR + "/server", UNII_SITE: SITE, UNII_ADMIN: "paulo", UNII_IP_HEADER: "cf-connecting-ip" },
    stdout : "pipe",
    stderr : "inherit",
  });
  let out = "";
  const reader = proc.stdout.getReader();
  while (!/[0-9A-Z]{4}-[0-9A-Z]{4}/.test(out)) {
    const { value, done } = await reader.read();
    if (done) {
      throw new Error("the server ended before printing the admin's code");
    }
    out += new TextDecoder().decode(value);
  }
  reader.releaseLock();
  const code = out.match(/[0-9A-Z]{4}-[0-9A-Z]{4}/)![0];
  // the code is printed before the server listens: asked again until it does
  const ask = () => fetch(SITE + "/api/code", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ code, device: "test" }) });
  let res = await ask().catch(() => null);
  for (let i = 0; res === null && i < 100; i++) {
    await Bun.sleep(50);
    res = await ask().catch(() => null);
  }
  token = (await res!.json()).token;
  expect(token).toMatch(/^[\w-]{43}$/);
});

afterAll(async () => {
  proc.kill();
  await proc.exited;
  fs.rmSync(DIR, { recursive: true, force: true });
});

const auth = () => ({ authorization: "Bearer " + token });

// a body of n bytes, streamed: no content-length, as a chunked upload
function chunked(n: number): ReadableStream<Uint8Array> {
  let left = n;
  return new ReadableStream({
    pull(c) {
      const k = Math.min(left, 2 ** 20);
      left -= k;
      k > 0 ? c.enqueue(new Uint8Array(k)) : c.close();
    },
  });
}

// a grayscale PNG of w×h black pixels: a few KB that decode to w*h bytes
function png(w: number, h: number): Buffer {
  const chunk = (type: string, data: Buffer) => {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type), data]);
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(zlib.crc32(body));
    return Buffer.concat([len, body, crc]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8;   // bit depth
  ihdr[9] = 0;   // grayscale
  const raw = zlib.deflateSync(Buffer.alloc((w + 1) * h), { level: 9 });
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", raw), chunk("IEND", Buffer.alloc(0))]);
}

test("upstream's email and terminal sign-in, self-deletion and installer are gone", async () => {
  for (const [method, path] of [["POST", "/api/login"], ["GET", "/auth?t=x"], ["POST", "/auth"], ["GET", "/api/wait"], ["POST", "/api/delete"], ["GET", "/install.sh"]]) {
    const res = await fetch(SITE + path, { method, headers: { "content-type": "application/json" }, body: method === "POST" ? "{}" : undefined });
    expect([path, res.status]).toEqual([path, 404]);
  }
});

test("a body read whole is small: over 64 KB, or streamed with no length, is refused before it is read", async () => {
  const big = await fetch(SITE + "/api/push", { method: "POST", headers: { ...auth(), "content-type": "application/json" }, body: "x".repeat(65 * 1024) });
  expect(big.status).toBe(413);
  const stream = await fetch(SITE + "/api/code", { method: "POST", headers: { "content-type": "application/json" }, body: chunked(10), duplex: "half" } as RequestInit);
  expect(stream.status).toBe(413);
  // small ones pass: a logout, an empty POST
  expect((await fetch(SITE + "/api/push/off", { method: "POST", headers: { ...auth(), "content-type": "application/json" }, body: "{}" })).status).not.toBe(413);
  expect((await fetch(SITE + "/api/app", { method: "POST", headers: auth() })).status).not.toBe(413);
});

test("an act's body is capped by its kind: images counted and sized, a recording, an import", async () => {
  const act = (q: string, body: BodyInit, more: object = {}) => fetch(SITE + "/api/act?" + q, { method: "POST", headers: auth(), body, ...more } as RequestInit);
  expect((await act("$=say&id=a1&sizes=" + Array(21).fill(10).join(","), "x")).status).toBe(413);
  expect((await act("$=say&id=a2&sizes=" + (21 * 2 ** 20), "x")).status).toBe(413);
  expect((await act("$=say&id=a3&sizes=1.5", "x")).status).toBe(413);
  // the length said, refused at once; streamed, refused as it passes the cap
  expect((await act("$=voice&id=a4&type=audio/mp4", new Uint8Array(26 * 2 ** 20))).status).toBe(413);
  expect((await act("$=voice&id=a5&type=audio/mp4", chunked(26 * 2 ** 20), { duplex: "half" })).status).toBe(413);
  expect((await act("$=say&id=a6&sizes=", chunked(5 * 2 ** 20), { duplex: "half" })).status).toBe(413);
  // a message of text alone, well under the cap, is taken
  const ok = await act("$=say&id=a7&sizes=", "olá");
  expect(ok.status).toBe(200);
});

test("an image over 16 megapixels is refused before it is decoded; one under is scaled", async () => {
  const dir = fs.mkdtempSync(DIR + "/local/img-");
  const mem = { dir } as any;
  const bomb = png(8192, 8192);
  expect(bomb.length).toBeLessThan(200_000);
  const before = process.memoryUsage().rss;
  expect(await Memory.image_add(mem, bomb)).toBeNull();
  expect(process.memoryUsage().rss - before).toBeLessThan(100 * 2 ** 20);
  const name = await Memory.image_add(mem, png(4000, 4000));
  expect(name).toMatch(/^[0-9a-f]{16}\.png$/);
  expect(fs.readdirSync(dir, { recursive: true }).some((f) => String(f).endsWith(name + ".jpg"))).toBe(true);
});

test("every answer says nosniff, no framing, same-origin referrer; no HSTS on http", async () => {
  for (const path of ["/", "/admin", "/api/app", "/nope"]) {
    const res = await fetch(SITE + path);
    expect(res.headers.get("x-content-type-options")).toBe("nosniff");
    expect(res.headers.get("x-frame-options")).toBe("DENY");
    expect(res.headers.get("referrer-policy")).toBeTruthy();
    expect(res.headers.get("strict-transport-security")).toBeNull();
  }
});
