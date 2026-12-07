// Pages test
// ==========
// `bun test --isolate Pages.test.ts`. The pages Elumem writes for its
// user (Pages.ts): written, rewritten, listed newest first, removed,
// capped (name, title, size, count); the tools that reach them
// (Skills.ts page and pages: the master's only, never the night's); and
// the app's routes, whose document a browser runs with no origin and no
// request out.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-pages-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Pages } = await import("./Pages.ts");
const { Skills } = await import("./Skills.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);

afterAll(() => {
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const DOC = "<!doctype html><html><head><title>x</title></head><body><h1>Viagem</h1><script>document.title = 'ok'</script></body></html>";

test("Pages.set: written, rewritten, listed newest first, removed", () => {
  const dir = DIR + "/users/1/pages";
  expect(Pages.list(dir)).toEqual([]);
  expect(Pages.show(dir)).toBe("No pages yet.");
  expect(Pages.set(dir, "resumo-viagem", "  Resumo da\nviagem ", DOC, 1000)).toEqual({ text: expect.stringContaining("Saved page resumo-viagem (\"Resumo da viagem\", " + DOC.length + " bytes)"), fail: false });
  expect(Pages.set(dir, "Plano", "Plano da obra", "<p>obra</p>", 2000).fail).toBe(false);
  expect(Pages.list(dir)).toEqual([
    { name: "plano", title: "Plano da obra", at: 2000, size: 11 },
    { name: "resumo-viagem", title: "Resumo da viagem", at: 1000, size: DOC.length },
  ]);
  expect(Pages.read(dir, "resumo-viagem")).toBe(DOC);
  expect(Pages.show(dir)).toBe("plano · 1970-01-01 · 11 bytes · Plano da obra\nresumo-viagem · 1970-01-01 · " + DOC.length + " bytes · Resumo da viagem");

  // the same name again: that page whole, anew
  expect(Pages.set(dir, "resumo-viagem", "Viagem a Lisboa", "<p>ção</p>", 3000).text).toStartWith("Rewrote page resumo-viagem (\"Viagem a Lisboa\", 12 bytes)");
  expect(Pages.list(dir).map((p) => p.name)).toEqual(["resumo-viagem", "plano"]);
  expect(Pages.read(dir, "resumo-viagem")).toBe("<p>ção</p>");

  // empty html: the page goes, its file too
  expect(Pages.set(dir, "plano", "", "  ")).toEqual({ text: "Removed page plano.", fail: false });
  expect(Pages.set(dir, "plano", "", "")).toEqual({ text: "No page plano to remove.", fail: false });
  expect(Pages.read(dir, "plano")).toBe(null);
  expect(fs.existsSync(dir + "/plano.html")).toBe(false);
  expect(Pages.remove(dir, "resumo-viagem")).toBe(true);
  expect(Pages.remove(dir, "resumo-viagem")).toBe(false);
  expect(Pages.list(dir)).toEqual([]);
});

test("Pages.set: what it refuses, and a name is never a path", () => {
  const dir = DIR + "/users/2/pages";
  for (const name of ["", "../x", "a/b", "a.b", "-a", "a b", "x".repeat(41), "index.json"]) {
    expect(Pages.set(dir, name, "T", DOC).fail).toBe(true);
    expect(Pages.read(dir, name)).toBe(null);
    expect(Pages.remove(dir, name)).toBe(false);
  }
  expect(fs.existsSync(dir)).toBe(false);
  expect(Pages.set(dir, "a", "", DOC)).toEqual({ text: expect.stringContaining("needs a title"), fail: true });
  expect(Pages.set(dir, "a", "t".repeat(121), DOC).fail).toBe(true);
  expect(Pages.set(dir, "a", "T", "x".repeat(100 * 1024 + 1))).toEqual({ text: expect.stringContaining("Too long: a page holds 102400 bytes, this is 102401"), fail: true });
  expect(Pages.set(dir, "a", "T", "x".repeat(100 * 1024)).fail).toBe(false);
  // a file there with no entry in the index is no page
  fs.writeFileSync(dir + "/stray.html", "x");
  expect(Pages.read(dir, "stray")).toBe(null);
  // an index that can't be read: no pages, and the next write starts it anew
  fs.writeFileSync(dir + "/index.json", "{");
  expect(Pages.list(dir)).toEqual([]);
  expect(Pages.set(dir, "b", "B", "<p>b</p>", 5).fail).toBe(false);
  expect(Pages.list(dir)).toEqual([{ name: "b", title: "B", at: 5, size: 8 }]);
});

test("Pages.set: a hundred pages at most; one there is can still be rewritten", () => {
  const dir = DIR + "/users/3/pages";
  for (let i = 0; i < 100; i++) {
    expect(Pages.set(dir, "p" + i, "P" + i, "<p>" + i + "</p>", i).fail).toBe(false);
  }
  expect(Pages.set(dir, "p100", "P", "<p></p>")).toEqual({ text: expect.stringContaining("Too many pages (100 at most)"), fail: true });
  expect(Pages.set(dir, "p7", "Sete", "<p>7</p>").fail).toBe(false);
  expect(Pages.set(dir, "p8", "", "").fail).toBe(false);
  expect(Pages.set(dir, "p100", "P", "<p></p>").fail).toBe(false);
});

test("Skills: page and pages are the master's, never the night's", async () => {
  const dir = DIR + "/users/4";
  const skill = Skills.of(cloud, "4", dir);
  expect(skill.specs.map((s) => s.name)).toContain("page");
  expect(skill.specs.map((s) => s.name)).toContain("pages");
  expect(skill.night.map((s) => s.name)).not.toContain("page");
  expect(skill.night.map((s) => s.name)).not.toContain("pages");
  expect(await skill.call("pages", {}, false)).toEqual({ text: "No pages yet.", fail: false });
  expect((await skill.call("page", { name: "notas", title: "Notas", html: DOC }, false)).fail).toBe(false);
  expect((await skill.call("pages", {}, false)).text).toContain("notas · ");
  expect(await skill.call("pages", { name: "notas" }, false)).toEqual({ text: DOC, fail: false });
  expect(await skill.call("pages", { name: "nada" }, false)).toEqual({ text: "No page nada.", fail: true });
  expect(await skill.call("page", { name: "Não", title: "x", html: DOC }, false)).toEqual({ text: expect.stringContaining("No page \"não\""), fail: true });
  // where the app's routes read them
  expect(Pages.dir("4")).toBe(dir + "/pages");
  expect(Pages.read(Pages.dir("4"), "notas")).toBe(DOC);
});

test("Pages.http: the app's list, a document shut in, delete; each user their own", async () => {
  const ana = { id: "5", name: "ana" } as any;
  const bia = { id: "6", name: "bia" } as any;
  const get = (path: string, user: any) => Pages.http(new Request("http://x" + path), user);
  const post = (body: unknown, user: any, type = "application/json") =>
    Pages.http(new Request("http://x/api/pages/delete", { method: "POST", headers: { "content-type": type }, body: JSON.stringify(body) }), user);
  Pages.set(Pages.dir("5"), "viagem", "Viagem", DOC, 10);
  Pages.set(Pages.dir("5"), "obra", "Obra", "<p>obra</p>", 20);

  // not this file's, or nobody signed in
  expect(await get("/api/pages", null)).toBe(null);
  expect(await get("/api/pages/viagem", null)).toBe(null);
  expect(await get("/api/page", ana)).toBe(null);
  expect(await get("/api/pagesx", ana)).toBe(null);

  const list = await get("/api/pages", ana);
  expect(list!.headers.get("cache-control")).toBe("no-store");
  expect(await list!.json()).toEqual({ pages: [{ name: "obra", title: "Obra", at: 20, size: 11 }, { name: "viagem", title: "Viagem", at: 10, size: DOC.length }] });
  expect(await (await get("/api/pages", bia))!.json()).toEqual({ pages: [] });

  const page = await get("/api/pages/viagem", ana);
  expect(page!.status).toBe(200);
  expect(await page!.text()).toBe(DOC);
  expect(page!.headers.get("content-type")).toBe("text/html; charset=utf-8");
  expect(page!.headers.get("cache-control")).toBe("no-store");
  const policy = page!.headers.get("content-security-policy")!;
  // no origin (so no cookie, no call as the user), scripts of its own only, no request out
  expect(policy).toStartWith("sandbox allow-scripts allow-modals;");
  expect(policy).not.toContain("allow-same-origin");
  expect(policy).toContain("default-src 'none'");
  expect(policy).toContain("form-action 'none'");
  expect(policy).not.toMatch(/https?:|\*/);

  // another's page, one that isn't, a path for a name
  expect((await get("/api/pages/viagem", bia))!.status).toBe(404);
  expect((await get("/api/pages/nada", ana))!.status).toBe(404);
  expect((await get("/api/pages/..%2F..%2Fcloud.db", ana))!.status).toBe(404);
  expect((await get("/api/pages/index.json", ana))!.status).toBe(404);

  expect(await post({ name: "viagem" }, ana, "text/plain")).toBe(null);
  expect((await post({ name: "viagem" }, bia))!.status).toBe(404);
  expect(await (await post({ name: "viagem" }, ana))!.json()).toEqual({ ok: true });
  expect((await post({ name: "viagem" }, ana))!.status).toBe(404);
  expect((await get("/api/pages/viagem", ana))!.status).toBe(404);
  expect((await (await get("/api/pages", ana))!.json()).pages.map((p: any) => p.name)).toEqual(["obra"]);
});
