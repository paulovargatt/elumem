// Todo test
// =========
// `bun test --isolate Todo.test.ts`. A user's pending list (Todo.ts): an
// item put on it in a few words, with the day it is due by or none,
// refused when it makes no sense, the same words never twice; one taken
// off, by Elumem or by the user's tick, kept a week so it isn't put
// back, then gone; how many it holds; what a turn is told of it; the
// app's routes, each user's own; and the tools, the agent's and the
// night's.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-todo-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Disk } = await import("./Disk.ts");
const { Skills } = await import("./Skills.ts");
const { Todo } = await import("./Todo.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);

afterAll(async () => {
  await Disk.synced();
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const TZ = "America/Sao_Paulo";
const HOUR = 36e5;
const DAY = 864e5;

// Monday 2026-12-07 12:00 in São Paulo
const NOW = Date.UTC(2026, 11, 7, 15, 0);

const HEAD = "The user's pending list: what they need to do, with no time set (you keep it with todo and done; they see it in their app and tick what is done):\n";

let dirs = 0;
const fresh = () => DIR + "/list-" + ++dirs;

test("an item: a few words and a day or none, refused when it makes no sense, the same words once", async () => {
  const dir = fresh();
  expect(Todo.load(dir)).toEqual({ next: 1, items: [] });
  expect(Todo.add(dir, {}, NOW)).toBe("An item needs its `text`: the thing to do, in a few words, as the user will read it.");
  expect(Todo.add(dir, { text: "   " }, NOW)).toStartWith("An item needs its `text`");
  expect(Todo.add(dir, { text: "Ligar", due: "sexta" }, NOW)).toStartWith("`due` is the day it is due by");
  expect(Todo.add(dir, { text: "Ligar", due: "2026-02-30" }, NOW)).toStartWith("`due` is the day it is due by");
  expect(Todo.add(dir, { text: "Ligar", due: "2026-12-11T15:00" }, NOW)).toStartWith("`due` is the day it is due by");
  const one = Todo.add(dir, { text: "  Ligar   pro\ncontador " }, NOW);
  expect(one).toEqual({ id: 1, text: "Ligar pro contador", made: NOW, due: "", done: 0, by: "" });
  await Disk.synced();
  const two = Todo.add(dir, { text: "Mandar o orçamento para a Maria", due: "2026-12-11" }, NOW + HOUR);
  expect(two).toMatchObject({ id: 2, due: "2026-12-11" });
  await Disk.synced();
  // the same words, whatever their case, accents and punctuation
  expect(Todo.add(dir, { text: "ligar pro CONTADOR!" }, NOW + 2 * HOUR)).toBe("Already on the list: #1.");
  const long = Todo.add(dir, { text: "x".repeat(300) }, NOW + 3 * HOUR) as any;
  expect(Array.from(long.text).length).toBe(140);
  expect(long.text).toEndWith("…");
  expect(Todo.open(Todo.load(dir)).map((t) => t.id)).toEqual([1, 2, 3]);
});

test("taken off: by Elumem or by the user's tick, once; not put back for a week unless it came up again", async () => {
  const dir = fresh();
  Todo.add(dir, { text: "Comprar ração" }, NOW);
  await Disk.synced();
  Todo.add(dir, { text: "Renovar o seguro" }, NOW);
  await Disk.synced();
  expect(Todo.done(dir, 9, "user", NOW + HOUR)).toBeNull();
  expect(Todo.done(dir, "x", "user", NOW + HOUR)).toBeNull();
  expect(Todo.done(dir, 1, "user", NOW + HOUR)).toMatchObject({ id: 1, done: NOW + HOUR, by: "user" });
  await Disk.synced();
  expect(Todo.done(dir, 1, "elumem", NOW + 2 * HOUR)).toBeNull();
  expect(Todo.done(dir, "2", "elumem", NOW + 2 * HOUR)).toMatchObject({ id: 2, by: "elumem" });
  await Disk.synced();
  expect(Todo.open(Todo.load(dir))).toEqual([]);
  expect(Todo.add(dir, { text: "comprar ração" }, NOW + DAY)).toBe("This was taken off the list not long ago: don't put it back unless they say it came up again.");
  const again = Todo.add(dir, { text: "comprar ração", again: true }, NOW + DAY);
  expect(again).toMatchObject({ id: 3, text: "comprar ração" });
  await Disk.synced();
  // a week on, what was taken off is gone from the file, and its words are free
  const later = Todo.add(dir, { text: "Renovar o seguro" }, NOW + 8 * DAY);
  expect(later).toMatchObject({ id: 4 });
  expect(Todo.load(dir).items.map((t) => t.id)).toEqual([3, 4]);
});

test("how many: thirty pending at most, and one taken off makes room", async () => {
  const dir = fresh();
  for (let i = 1; i <= 30; i++) {
    expect(typeof Todo.add(dir, { text: "Coisa " + i }, NOW + i)).toBe("object");
    await Disk.synced();
  }
  expect(Todo.add(dir, { text: "Mais uma" }, NOW + 40)).toBe("The list already holds 30 items, the most: take off what no longer holds (done) before adding.");
  Todo.done(dir, 7, "user", NOW + 50);
  await Disk.synced();
  expect(Todo.add(dir, { text: "Mais uma" }, NOW + 60)).toMatchObject({ id: 31 });
  expect(Todo.open(Todo.load(dir)).length).toBe(30);
});

test("what a turn is told: what is pending, the oldest first, and what was taken off lately", async () => {
  const dir = fresh();
  expect(Todo.show(Todo.load(dir), NOW, TZ)).toBe("");
  Todo.add(dir, { text: "Ligar pro contador" }, NOW - 6 * DAY);
  await Disk.synced();
  Todo.add(dir, { text: "Mandar o orçamento para a Maria", due: "2026-12-11" }, NOW - HOUR);
  await Disk.synced();
  Todo.add(dir, { text: "Comprar ração" }, NOW - HOUR);
  await Disk.synced();
  expect(Todo.show(Todo.load(dir), NOW, TZ)).toBe(HEAD + "- #1 \"Ligar pro contador\" (since 2026-12-01)\n- #2 \"Mandar o orçamento para a Maria\", due by 2026-12-11 (since 2026-12-07)\n- #3 \"Comprar ração\" (since 2026-12-07)");
  Todo.done(dir, 3, "user", NOW - 30 * 6e4);
  await Disk.synced();
  Todo.done(dir, 1, "elumem", NOW - 10 * 6e4);
  await Disk.synced();
  expect(Todo.show(Todo.load(dir), NOW, TZ)).toBe(HEAD + "- #2 \"Mandar o orçamento para a Maria\", due by 2026-12-11 (since 2026-12-07)\nTaken off the list lately (never put these back): \"Ligar pro contador\" (you, 12-07); \"Comprar ração\" (they ticked it, 12-07).");
  Todo.done(dir, 2, "user", NOW);
  await Disk.synced();
  expect(Todo.show(Todo.load(dir), NOW, TZ)).toStartWith(HEAD + "(nothing pending)\nTaken off the list lately");
  // a week on: nothing to tell
  expect(Todo.show(Todo.load(dir), NOW + 8 * DAY, TZ)).toBe("");
});

test("Todo.http: a session's own list by GET, a tick by POST, nothing else", async () => {
  const user = { id: "7", name: "maria" } as any;
  const get = (path = "/api/todos", method = "GET") => new Request("http://127.0.0.1" + path, { method });
  const post = (body: unknown, type = "application/json", path = "/api/todos/done") =>
    new Request("http://127.0.0.1" + path, { method: "POST", headers: { "content-type": type }, body: JSON.stringify(body) });
  expect(await Todo.http(get(), null)).toBeNull();
  expect(await Todo.http(get("/api/todosx"), user)).toBeNull();
  expect(await Todo.http(get("/api/todos", "DELETE"), user)).toBeNull();
  expect(await (await Todo.http(get(), user))!.json()).toEqual({ todos: [] });
  const made = Todo.add(Todo.dir("7"), { text: "Ligar pro contador", due: "2026-12-11" }) as any;
  await Disk.synced();
  Todo.add(Todo.dir("8"), { text: "De outra pessoa" });
  await Disk.synced();
  const list = await Todo.http(get(), user);
  expect(list!.headers.get("cache-control")).toBe("no-store");
  expect(await list!.json()).toEqual({ todos: [{ id: 1, text: "Ligar pro contador", due: "2026-12-11", made: made.made }] });
  expect(await Todo.http(post({ id: 1 }, "text/plain"), user)).toBeNull();
  const none = await Todo.http(post({ id: 5 }), user);
  expect(none!.status).toBe(409);
  expect(await none!.json()).toEqual({ error: "Essa pendência não está mais na lista." });
  expect(await (await Todo.http(post({ id: 1 }), user))!.json()).toEqual({ ok: true });
  await Disk.synced();
  expect((await Todo.http(post({ id: 1 }), user))!.status).toBe(409);
  expect(await (await Todo.http(get(), user))!.json()).toEqual({ todos: [] });
  expect(Todo.load(Todo.dir("7")).items[0]).toMatchObject({ by: "user" });
  // another user's is untouched
  expect(Todo.open(Todo.load(Todo.dir("8"))).map((t) => t.text)).toEqual(["De outra pessoa"]);
});

test("Skills: todo and done are the agent's and the night's", async () => {
  const m = Access.create(cloud, { login: "rita" }) as any;
  const dir = DIR + "/users/" + m.id;
  const skill = Skills.of(cloud, m.id, dir);
  for (const list of [skill.specs, skill.night]) {
    const names = list.map((s: any) => s.name);
    expect(names).toContain("todo");
    expect(names).toContain("done");
  }
  expect(await skill.call("todo", {}, false)).toEqual({ text: "An item needs its `text`: the thing to do, in a few words, as the user will read it.", fail: true });
  const made = await skill.call("todo", { text: "Mandar o contrato pro Marcos", due: "2026-12-11" }, false);
  expect(made.fail).toBe(false);
  expect(made.text).toMatch(/^On the list: #1 "Mandar o contrato pro Marcos", due by 2026-12-11 \(since \d{4}-\d\d-\d\d\)\.$/);
  await Disk.synced();
  // the night's too
  expect((await skill.call("todo", { text: "Renovar o seguro" }, true)).fail).toBe(false);
  await Disk.synced();
  expect(await skill.call("done", { id: 3 }, false)).toEqual({ text: "No item #3 pending.", fail: true });
  expect(await skill.call("done", { id: 1 }, true)).toEqual({ text: "Off the list: \"Mandar o contrato pro Marcos\".", fail: false });
  await Disk.synced();
  expect(Todo.load(dir).items.map((t) => [t.id, t.by])).toEqual([[1, "elumem"], [2, ""]]);
});
