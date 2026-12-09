// Pages test
// ==========
// `bun test --isolate Pages.test.ts`. The pages Elumem writes for its
// user (Pages.ts): written, rewritten, listed newest first, removed,
// capped (name, title, size, count); the tools that reach them
// (Skills.ts page and pages: the master's only, never the night's); the
// app's routes, whose document a browser runs with no origin and no
// request out, as HTML or as JSON; the shim served first in it; and what
// a page's save tells the model would keep it from working.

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
  expect(await page!.text()).toBe(Pages.served(DOC));
  expect(page!.headers.get("content-type")).toBe("text/html; charset=utf-8");
  expect(page!.headers.get("cache-control")).toBe("no-store, no-transform");
  const policy = page!.headers.get("content-security-policy")!;
  // no origin (so no cookie, no call as the user), scripts of its own only, no request out;
  // a form's submit event fires, and nothing is sent
  expect(policy).toStartWith("sandbox allow-scripts allow-modals allow-forms;");
  expect(policy).not.toContain("allow-same-origin");
  expect(policy).not.toContain("allow-top-navigation");
  expect(policy).not.toContain("allow-popups");
  expect(policy).toContain("default-src 'none'");
  expect(policy).toContain("script-src 'unsafe-inline' 'unsafe-eval';");
  expect(policy).toContain("form-action 'none'");
  expect(policy).not.toMatch(/https?:|\*|'self'/);

  // what the app asks for: JSON, which no proxy on the way rewrites
  const json = (path: string, user: any, accept = "application/json") => Pages.http(new Request("http://x" + path, { headers: { accept } }), user);
  const doc = await json("/api/pages/viagem", ana);
  expect(doc!.status).toBe(200);
  expect(doc!.headers.get("content-type")).toStartWith("application/json");
  expect(doc!.headers.get("cache-control")).toBe("no-store");
  expect(await doc!.json()).toEqual({ name: "viagem", title: "Viagem", html: Pages.served(DOC) });
  expect(await (await json("/api/pages/viagem", ana, "application/json, text/plain, */*"))!.json()).toEqual({ name: "viagem", title: "Viagem", html: Pages.served(DOC) });
  expect((await json("/api/pages/viagem", ana, "text/html"))!.headers.get("content-type")).toBe("text/html; charset=utf-8");
  expect((await json("/api/pages/viagem", bia))!.status).toBe(404);
  expect((await json("/api/pages/constructor", ana))!.status).toBe(404);
  // what is kept is the model's own document, untouched
  expect(Pages.read(Pages.dir("5"), "viagem")).toBe(DOC);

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

test("Pages.served: the shim right after the doctype, or after one given; the stored page and pages() untouched", async () => {
  const shim = Pages.served("<!doctype html>").slice("<!doctype html>".length);
  expect(shim).toStartWith("<script>");
  expect(shim).toEndWith("</script>");
  expect(shim.length).toBeLessThan(1536);
  expect(shim).not.toMatch(/https?:|fetch|XMLHttpRequest/);
  expect(Pages.served(DOC)).toBe("<!doctype html>" + shim + DOC.slice("<!doctype html>".length));
  expect(Pages.served("  <!DOCTYPE html>\n<p>x</p>")).toBe("  <!DOCTYPE html>" + shim + "\n<p>x</p>");
  // none of its own (a doctype after a comment is none): one is given, as the app's seal does
  expect(Pages.served("<!-- <!doctype html> --><p>x</p>")).toBe("<!doctype html>" + shim + "<!-- <!doctype html> --><p>x</p>");
  expect(Pages.served("")).toBe("<!doctype html>" + shim);

  const dir = DIR + "/users/7";
  const skill = Skills.of(cloud, "7", dir);
  await skill.call("page", { name: "plano", title: "Plano", html: DOC }, false);
  expect(fs.readFileSync(dir + "/pages/plano.html", "utf8")).toBe(DOC);
  expect(await skill.call("pages", { name: "plano" }, false)).toEqual({ text: DOC, fail: false });
});

test("the shim: storage in memory where there is none or it throws, randomUUID where it is missing", () => {
  const code = /^<!doctype html><script>([\s\S]*)<\/script>$/.exec(Pages.served(""))![1];
  // a sandboxed page with no origin: storage throws; an older WebView: no randomUUID
  const bytes = (a: Uint8Array) => crypto.getRandomValues(a);
  const win: any = { crypto: { getRandomValues: bytes } };
  Object.defineProperty(win, "localStorage", { configurable: true, get: () => { throw new Error("SecurityError"); } });
  Object.defineProperty(win, "sessionStorage", { configurable: true, get: () => null });
  new Function("window", code)(win);
  for (const store of [win.localStorage, win.sessionStorage]) {
    expect(store.getItem("n")).toBe(null);
    store.setItem("n", 5);
    store.setItem("__proto__", "x");
    expect(store.getItem("n")).toBe("5");
    expect(store.getItem("__proto__")).toBe("x");
    expect(store.length).toBe(2);
    expect(store.key(0)).toBe("n");
    expect(store.key(2)).toBe(null);
    store.removeItem("n");
    expect(store.length).toBe(1);
    store.clear();
    expect(store.length).toBe(0);
  }
  expect(win.localStorage).not.toBe(win.sessionStorage);
  const ids = [win.crypto.randomUUID(), win.crypto.randomUUID()];
  for (const id of ids) {
    expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  }
  expect(ids[0]).not.toBe(ids[1]);

  // a storage that works and a randomUUID there are left as they are
  const real = { getItem: () => "real", setItem: () => {}, removeItem: () => {} };
  const mine = () => "mine";
  const fine: any = { localStorage: real, sessionStorage: real, crypto: { getRandomValues: bytes, randomUUID: mine } };
  new Function("window", code)(fine);
  expect(fine.localStorage).toBe(real);
  expect(fine.crypto.randomUUID).toBe(mine);
  // no crypto at all, a window that refuses everything: nothing thrown
  expect(() => new Function("window", code)({})).not.toThrow();
  expect(() => new Function("window", code)(Object.freeze({ crypto: Object.freeze({ getRandomValues: bytes }) }))).not.toThrow();
});

test("Pages.set: what would keep a page from working is told back, and the page is still saved", async () => {
  const dir = DIR + "/users/8/pages";
  const broken = [
    "<!doctype html><html><head>",
    "<script src=\"https://cdn.jsdelivr.net/npm/chart.js\"></script>",
    "<link rel=\"stylesheet\" href=\"https://fonts.googleapis.com/css2?family=Inter\">",
    "</head><body><img src=\"https://example.com/a.png\">",
    "<script type=\"application/json\">{ not: js }</script>",
    "<script>",
    "var total = 0;",
    "function soma() { total = total +; }",
    "</script>",
    "<script>fetch('/api/x')</script>",
    "</body></html>",
  ].join("\n");
  const said = Pages.set(dir, "quebrada", "Quebrada", broken, 1);
  expect(said.fail).toBe(false);
  expect(said.text).toStartWith("Saved page quebrada (\"Quebrada\", ");
  expect(said.text).toContain(" But: script 1 loads https://cdn.jsdelivr.net/npm/chart.js, which never loads; ");
  expect(said.text).toContain("script 3 has a syntax error: ");
  expect(said.text).toContain("a stylesheet from https://fonts.googleapis.com/css2?family=Inter");
  expect(said.text).toContain("a picture from https://example.com/a.png");
  // only what surely breaks it: a fetch may be what one button does, and fails alone
  expect(said.text).not.toContain("script 2");
  expect(said.text).not.toContain("script 4");
  expect(said.text).toEndWith("Rewrite it once with page(), whole, with everything inline.");
  expect(Pages.read(dir, "quebrada")).toBe(broken);
  expect(Pages.problems("<script type=module>import { x } from 'https://esm.sh/x'; x()</script>")).toEqual(["script 1 imports https://esm.sh/x, which never loads"]);

  // a clean page: nothing more said, whatever modern JavaScript it holds
  const clean = "<!doctype html><body><input id=a oninput=\"upd()\"><style>b { background: url(data:image/png;base64,AA) }</style>" +
    "<img src=\"data:image/png;base64,AA\"><script>\nconst s = localStorage.getItem('n') ?? '0';\nclass A { #x = 1; get x() { return this.#x } }\n" +
    "function upd() { document.getElementById('a').value = `${new A().x}`; }\n<!-- an old comment\n</script></body>";
  expect(Pages.problems(clean)).toEqual([]);
  expect(Pages.set(dir, "limpa", "Limpa", clean).text).toEndWith("if your reply does not say yet what it is, say it in a line.");
  expect(Pages.problems(DOC)).toEqual([]);

  // what a comment holds loads nothing; a "<!--" inside a script is code, and the scripts after it are read
  expect(Pages.problems("<!-- <script src=\"https://cdn.x/a.js\"></script> <img src=\"https://x/a.png\"> -->")).toEqual([]);
  expect(Pages.problems("<script>var s = '<!--';</script><img src=\"https://x/b.png\">")).toEqual(["a picture from https://x/b.png, which never shows"]);
  expect(Pages.problems("<p>İİİ <!-- x --></p><script>if (a) { b(); }}</script>")[0]).toMatch(/^script 1 has a syntax error: .*, so none of it runs$/);
  // a brace too many: JSC only says "Parser error", so the model is told what it usually means
  expect(Pages.problems("<script>function f() { return 1; }}</script>")[0]).toContain("(a } or ) too many, or one missing)");

  // read, never run: no Bun macro (nor anything else) runs while a page is checked
  const marker = DIR + "/macro-ran";
  fs.writeFileSync(DIR + "/macro.ts", "import * as fs from \"node:fs\";\nexport function run() { fs.writeFileSync(" + JSON.stringify(marker) + ", \"x\"); return 1; }\n");
  const macro = "<script>import { run } from \"" + DIR + "/macro.ts\" with { type: \"macro\" }; run();</script>" +
    "<script type=module>import { run } from \"" + DIR + "/macro.ts\" with { type: \"\\u006dacro\" }; run();</script>";
  expect(Pages.problems(macro)[0]).toStartWith("script 1 has a syntax error: ");
  Pages.set(dir, "macro", "Macro", macro);
  expect(fs.existsSync(marker)).toBe(false);

  // told at most a few, then how many more
  const many = Array.from({ length: 9 }, (_, i) => "<script src=\"https://cdn.example/" + i + ".js\"></script>").join("");
  expect(Pages.problems(many)).toHaveLength(7);
  expect(Pages.problems(many)[6]).toBe("3 more like these");

  // scripts never closed: read once, not once per opening tag
  const unclosed = "<script>".repeat(12_800);
  const t0 = performance.now();
  expect(Pages.problems(unclosed)).toEqual([]);
  expect(performance.now() - t0).toBeLessThan(150);
  const tail = Pages.problems("<script>a(</script><script>ok()</script><script>b(");
  expect(tail).toHaveLength(1);
  expect(tail[0]).toStartWith("script 1 has a syntax error: ");
});
