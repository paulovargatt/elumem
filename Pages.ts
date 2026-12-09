// Pages
// =====
// What Elumem writes for its user to look at rather than read as chat
// text: a page, one whole HTML document with its CSS and JavaScript
// inline (a summary laid out, a comparison, a plan with boxes to tick, a
// small calculator), made with the `page` tool (Skills.ts) and opened in
// the app, full screen.
//
// A page is the model's own HTML, so wherever it is shown it runs shut
// in: nothing of the network, nothing of the session.
//
// - The app fetches the document with its session and loads it into the
//   one WebView it has, which loads nothing else and reaches nothing
//   (android PageScreen.kt).
// - A browser that opens GET /api/pages/<name> gets it under a policy
//   (CSP) that makes it a document of no origin: its scripts run, and no
//   request leaves it (no fetch, no form, no image from outside), so it
//   can't act as the user on this site nor tell anyone what it holds.
//
// What is served is the stored document with SHIM as its first script: a
// shut-in page has no storage (or one that throws) and maybe no
// crypto.randomUUID, and a script that trips on either dies whole. The
// app asks for it as JSON: a proxy in front of the server may rewrite the
// scripts of any HTML it passes (Cloudflare's Rocket Loader makes them
// wait for a loader the shut-in page can never fetch), never JSON.
//
// A page is saved as the model wrote it, and what surely keeps it from
// working (a script that doesn't parse; a script, stylesheet or picture
// from the network) is told back to the model in the tool's answer, to
// rewrite it once (`problems`).
//
// A user's pages are files in their dir, users/<id>/pages: <name>.html
// each, and index.json with each one's title, time and size, by name,
// written whole then moved in place. Few and small on purpose (LIMITS):
// a page is written by the model, token by token.

import * as fs from "node:fs";
import * as config from "./Config.ts";
import type { User } from "./Cloud.ts";
import { Disk } from "./Disk.ts";

// Types
// =====

// a page as listed: its handle, what the user reads of it, when it was
// last written (ms) and its document's bytes
export type Page = { name: string; title: string; at: number; size: number };

type Index = Record<string, { title: string; at: number; size: number }>;

// Constants
// =========

// a user's most pages, a document's most bytes, a title's most characters
const LIMITS = { pages: 100, html: 100 * 2 ** 10, title: 120 };

// a page's name: lowercase letters, digits and hyphens, a letter or digit
// first (so it is a file's name and a path's piece as it is)
const NAME = /^[a-z0-9][a-z0-9-]{0,39}$/;

// what a browser may do with a page: run its own inline scripts (eval too)
// and styles, show images, sound and fonts it carries itself, and nothing
// else: no origin (sandbox), no request out, no form sent (its submit
// event fires, the sending is blocked), no frame
const POLICY = [
  "sandbox allow-scripts allow-modals allow-forms",
  "default-src 'none'",
  "script-src 'unsafe-inline' 'unsafe-eval'",
  "style-src 'unsafe-inline'",
  "img-src data: blob:",
  "media-src data: blob:",
  "font-src data:",
  "form-action 'none'",
  "base-uri 'none'",
  "frame-ancestors 'none'",
].join("; ");

// the first script of a served page (ES5, each step on its own): where
// localStorage or sessionStorage is missing or throws, one in memory that
// lasts while the page is open; where crypto.randomUUID is missing, one
const SHIM = "<script>(function(w){" +
  "function m(){var d=Object.create(null),s={" +
  "getItem:function(k){k=String(k);return k in d?d[k]:null}," +
  "setItem:function(k,v){d[String(k)]=String(v)}," +
  "removeItem:function(k){delete d[String(k)]}," +
  "clear:function(){d=Object.create(null)}," +
  "key:function(i){var a=Object.keys(d);return i>=0&&i<a.length?a[i]:null}};" +
  "Object.defineProperty(s,'length',{get:function(){return Object.keys(d).length}});return s};" +
  "['localStorage','sessionStorage'].forEach(function(n){try{var s=null;" +
  "try{s=w[n];if(s){s.setItem('_elumem','1');s.removeItem('_elumem')}}catch(e){s=null}" +
  "if(!s)Object.defineProperty(w,n,{configurable:true,value:m()})}catch(e){}});" +
  "try{var c=w.crypto;if(c&&!c.randomUUID&&c.getRandomValues)" +
  "Object.defineProperty(c,'randomUUID',{configurable:true,writable:true,value:function(){" +
  "var b=c.getRandomValues(new Uint8Array(16)),h='',i;b[6]=b[6]&15|64;b[8]=b[8]&63|128;" +
  "for(i=0;i<16;i++)h+=(i==4||i==6||i==8||i==10?'-':'')+(b[i]+256).toString(16).slice(1);return h}})}catch(e){}" +
  "})(window)</script>";

// a document's doctype, first in it (as the app finds it to seal a page)
const DOCTYPE = /^\s*<!doctype[^>]*>/i;

// what a script's type may say for the browser to run it as JavaScript
const SCRIPT = /^((text|application)\/(x-)?(java|ecma)script|module)$/i;

// a page's most problems told back
const TOLD = 6;

// a document with its comments blanked (spaces, so offsets hold), and
// scripts skipped whole (a "<!--" inside one is code); in one pass
function uncommented(html: string): string {
  let out = "";
  let at = 0;
  // found case-blind in the document itself (a lowercased copy may not
  // keep its offsets)
  const find = (re: RegExp, from: number) => {
    re.lastIndex = from;
    return re.exec(html)?.index ?? -1;
  };
  // where the next comment and script start (-1: none left; -2: not
  // looked for yet), each looked for again only once passed
  let c = -2;
  let sc = -2;
  for (;;) {
    if (c === -2 || (c >= 0 && c < at)) {
      c = html.indexOf("<!--", at);
    }
    if (sc === -2 || (sc >= 0 && sc < at)) {
      sc = find(/<script/gi, at);
    }
    if (c < 0) {
      break;
    }
    if (sc >= 0 && sc < c) {
      const shut = find(/<\/script/gi, sc);
      const to = shut < 0 ? html.length : shut;
      out += html.slice(at, to);
      at = to;
      if (shut < 0) {
        break;
      }
      continue;
    }
    const e = html.indexOf("-->", c + 4);
    const stop = e < 0 ? html.length : e + 3;
    out += html.slice(at, c) + " ".repeat(stop - c);
    at = stop;
  }
  return out + html.slice(at);
}

// an attribute's value in a tag's attributes (null: not there)
function attr(attrs: string, name: string): string | null {
  const got = new RegExp("(?:^|\\s)" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))", "i").exec(attrs);
  return got === null ? null : got[1] ?? got[2] ?? got[3] ?? "";
}

// Pages
// =====

export namespace Pages {

  // a user's pages dir
  export function dir(user: string): string {
    return config.DIR + "/users/" + user + "/pages";
  }

  // none, or unreadable: empty
  function index(dir: string): Index {
    try {
      const got = JSON.parse(fs.readFileSync(dir + "/index.json", "utf8"));
      const ok = got !== null && typeof got === "object" && !Array.isArray(got);
      return ok ? Object.fromEntries(Object.entries(got).filter(([name, p]: [string, any]) => NAME.test(name) && typeof p?.title === "string")) as Index : {};
    } catch {
      return {};
    }
  }

  function save(dir: string, all: Index): void {
    const file = dir + "/index.json";
    fs.writeFileSync(file + ".new", JSON.stringify(all));
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
  }

  // the newest first
  export function list(dir: string): Page[] {
    return Object.entries(index(dir))
      .map(([name, p]) => ({ name, title: p.title, at: Number(p.at) || 0, size: Number(p.size) || 0 }))
      .sort((a, b) => b.at - a.at || a.name.localeCompare(b.name));
  }

  // a page's document (null: none by that name)
  export function read(dir: string, name: string): string | null {
    if (!NAME.test(name) || !(name in index(dir))) {
      return null;
    }
    try {
      return fs.readFileSync(dir + "/" + name + ".html", "utf8");
    } catch {
      return null;
    }
  }

  // a page gone; whether there was one
  export function remove(dir: string, name: string): boolean {
    const all = index(dir);
    if (!NAME.test(name) || !(name in all)) {
      return false;
    }
    delete all[name];
    save(dir, all);
    fs.rmSync(dir + "/" + name + ".html", { force: true });
    return true;
  }

  // a page written whole, a new one or over the one of its name (empty
  // html: the page goes); what to tell the model, and whether it was
  // refused
  export function set(dir: string, name: string, title: string, html: string, now = Date.now()): { text: string; fail: boolean } {
    const id = String(name ?? "").trim().toLowerCase();
    const head = String(title ?? "").toWellFormed().replace(/\s+/g, " ").trim();
    const body = String(html ?? "").toWellFormed();
    if (!NAME.test(id)) {
      return { text: "No page \"" + id + "\": a name is lowercase letters, digits and hyphens, 40 at most, as resumo-viagem.", fail: true };
    }
    if (body.trim() === "") {
      return Pages.remove(dir, id) ? { text: "Removed page " + id + ".", fail: false } : { text: "No page " + id + " to remove.", fail: false };
    }
    if (head === "" || head.length > LIMITS.title) {
      return { text: "A page needs a title the user reads in their list, " + LIMITS.title + " characters at most.", fail: true };
    }
    const size = Buffer.byteLength(body);
    if (size > LIMITS.html) {
      return { text: "Too long: a page holds " + LIMITS.html + " bytes, this is " + size + ". Say less, or split it in two pages.", fail: true };
    }
    const all = index(dir);
    if (!(id in all) && Object.keys(all).length >= LIMITS.pages) {
      return { text: "Too many pages (" + LIMITS.pages + " at most): write over one there is, or remove one (pages lists them).", fail: true };
    }
    const again = id in all;
    fs.mkdirSync(dir, { recursive: true });
    const file = dir + "/" + id + ".html";
    fs.writeFileSync(file + ".new", body);
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
    save(dir, { ...all, [id]: { title: head, at: now, size } });
    const said = (again ? "Rewrote" : "Saved") + " page " + id + " (\"" + head + "\", " + size + " bytes). The app shows it as a card under this call: if your reply does not say yet what it is, say it in a line.";
    const wrong = Pages.problems(body);
    if (wrong.length === 0) {
      return { text: said, fail: false };
    }
    return { text: said + " But: " + wrong.join("; ") + ". Rewrite it once with page(), whole, with everything inline.", fail: false };
  }

  // what surely keeps a page from working as written, shut in: a classic
  // script that doesn't parse (so none of it runs), and a script, module
  // import, stylesheet or picture it takes from elsewhere (nothing comes).
  // Read, never run: a script is only compiled, as a function never called
  // (no Bun.Transpiler here: its macros run code while it reads). The most
  // TOLD, then how many more
  export function problems(page: string): string[] {
    // what the browser reads as tags: comments blanked (a commented-out
    // <script src> loads nothing, so it is no problem), offsets kept
    const html = uncommented(page);
    const all: string[] = [];
    const url = (u: string) => u.length > 80 ? u.slice(0, 77) + "..." : u;
    let n = 0;
    // each script by hand, its opening tag then the closing one after it:
    // a lazy match to "</script" from every opening tag of a page with no
    // closing one would read the whole page once per tag
    const open = /<script\b([^>]{0,2000})>/gi;
    const close = /<\/script\s*>/gi;
    for (let m = open.exec(html); m !== null; m = open.exec(html)) {
      close.lastIndex = open.lastIndex;
      const end = close.exec(html);
      if (end === null) {
        break;
      }
      const attrs = m[1];
      const code = page.slice(open.lastIndex, end.index);
      open.lastIndex = close.lastIndex;
      n++;
      const src = attr(attrs, "src");
      if (src !== null) {
        all.push("script " + n + " loads " + url(src) + ", which never loads");
        continue;
      }
      const type = (attr(attrs, "type") ?? "").trim();
      if (/^module$/i.test(type)) {
        for (const [, from] of code.matchAll(/\bimport\b[^"'`;\n]{0,200}["']((?:https?:)?\/\/[^"'\s]{1,400})["']/g)) {
          all.push("script " + n + " imports " + url(from) + ", which never loads");
        }
        continue;
      }
      if (type !== "" && !SCRIPT.test(type)) {
        continue;
      }
      try {
        new Function(code);
      } catch (e: any) {
        // JSC says only this when a brace or parenthesis closes too soon
        const what = String(e?.message ?? e).slice(0, 120);
        const hint = /^(SyntaxError: )?Parser error$/.test(what) ? " (a } or ) too many, or one missing)" : "";
        all.push("script " + n + " has a syntax error: " + what + hint + ", so none of it runs");
      }
    }
    for (const [tag] of html.matchAll(/<link\b[^>]{0,2000}>/gi)) {
      const href = attr(tag.slice(5), "href");
      if (/\bstylesheet\b/i.test(attr(tag.slice(5), "rel") ?? "") && href !== null && /^\s*(https?:)?\/\//i.test(href)) {
        all.push("a stylesheet from " + url(href) + ", which never loads");
      }
    }
    for (const [, src] of html.matchAll(/<img\b[^>]{0,2000}?\bsrc\s*=\s*["']?(https?:\/\/[^"'\s>]{1,400})/gi)) {
      all.push("a picture from " + url(src) + ", which never shows");
    }
    const told = [...new Set(all)];
    return told.length > TOLD ? [...told.slice(0, TOLD), (told.length - TOLD) + " more like these"] : told;
  }

  // the document as served: SHIM its first script, right after its
  // doctype, or after one given to it when it has none (the app puts its
  // policy before both, the same way)
  export function served(html: string): string {
    const doctype = DOCTYPE.exec(html);
    if (doctype === null) {
      return "<!doctype html>" + SHIM + html;
    }
    return html.slice(0, doctype[0].length) + SHIM + html.slice(doctype[0].length);
  }

  // the pages as the model reads them
  export function show(dir: string): string {
    const all = Pages.list(dir);
    const line = (p: Page) => p.name + " · " + new Date(p.at).toISOString().slice(0, 10) + " · " + p.size + " bytes · " + p.title;
    return all.length === 0 ? "No pages yet." : all.map(line).join("\n");
  }

  // The app
  // -------

  // the app's side of the user's pages. GET /api/pages: those there are,
  // the newest first. GET /api/pages/<name>: one's document as served,
  // under POLICY; asked with Accept: application/json, {name, title, html}
  // (what the app asks: no proxy rewrites JSON). POST /api/pages/delete
  // {name}. null: not this file's, or nobody signed in
  export async function http(req: Request, user: User | null, dir: string | null = null): Promise<Response | null> {
    const path = new URL(req.url).pathname;
    if (user === null || (path !== "/api/pages" && !path.startsWith("/api/pages/"))) {
      return null;
    }
    const at = dir ?? Pages.dir(user.id);
    if (req.method === "GET" && path === "/api/pages") {
      return Response.json({ pages: Pages.list(at) }, { headers: { "cache-control": "no-store" } });
    }
    if (req.method === "GET") {
      const name = path.slice("/api/pages/".length);
      const html = Pages.read(at, name);
      if (html === null) {
        return Response.json({ error: "Página não encontrada." }, { status: 404 });
      }
      if (/\bapplication\/json\b/i.test(req.headers.get("accept") ?? "")) {
        const all = index(at);
        const title = Object.hasOwn(all, name) ? all[name].title : name;
        return Response.json({ name, title, html: Pages.served(html) }, { headers: { "cache-control": "no-store", "vary": "accept" } });
      }
      return new Response(Pages.served(html), { headers: { "content-type": "text/html; charset=utf-8", "content-security-policy": POLICY, "cache-control": "no-store, no-transform", "vary": "accept" } });
    }
    if (req.method === "POST" && path === "/api/pages/delete" && /^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      const body = await req.json().catch(() => ({})) as any;
      return Pages.remove(at, String(body?.name ?? "")) ? Response.json({ ok: true }) : Response.json({ error: "Página não encontrada." }, { status: 404 });
    }
    return null;
  }

}
