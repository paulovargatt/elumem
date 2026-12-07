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

// what a browser may do with a page: run its own inline scripts and
// styles, show images, sound and fonts it carries itself, and nothing
// else: no origin (sandbox), no request out, no form sent, no frame
const POLICY = [
  "sandbox allow-scripts allow-modals",
  "default-src 'none'",
  "script-src 'unsafe-inline'",
  "style-src 'unsafe-inline'",
  "img-src data: blob:",
  "media-src data: blob:",
  "font-src data:",
  "form-action 'none'",
  "base-uri 'none'",
  "frame-ancestors 'none'",
].join("; ");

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
    return { text: (again ? "Rewrote" : "Saved") + " page " + id + " (\"" + head + "\", " + size + " bytes). The app shows it as a card under this call: say in a line what it is.", fail: false };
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
  // the newest first. GET /api/pages/<name>: one's document, under POLICY.
  // POST /api/pages/delete {name}. null: not this file's, or nobody
  // signed in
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
      const html = Pages.read(at, path.slice("/api/pages/".length));
      if (html === null) {
        return Response.json({ error: "Página não encontrada." }, { status: 404 });
      }
      return new Response(html, { headers: { "content-type": "text/html; charset=utf-8", "content-security-policy": POLICY, "cache-control": "no-store" } });
    }
    if (req.method === "POST" && path === "/api/pages/delete" && /^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      const body = await req.json().catch(() => ({})) as any;
      return Pages.remove(at, String(body?.name ?? "")) ? Response.json({ ok: true }) : Response.json({ error: "Página não encontrada." }, { status: 404 });
    }
    return null;
  }

}
