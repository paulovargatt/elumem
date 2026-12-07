// Senses test
// ===========
// `bun test --isolate Senses.test.ts`. What a user's phone tells Elumem
// (Senses.ts): a city taken in, kept while it is the same, moved to
// "before" when it changes, forgotten when turned off; a calendar's next
// days, cleaned, sorted and capped; how both read at the start of a
// turn's message, in the user's zone, and how they go stale; and the
// app's route, each user's own.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-senses-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Senses } = await import("./Senses.ts");

afterAll(() => {
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const TZ = "America/Sao_Paulo";
const HOUR = 36e5;
const DAY = 864e5;

// Monday 2026-12-07 12:00 in São Paulo
const NOW = Date.UTC(2026, 11, 7, 15, 0);
const HEAD = "From the user's phone (it tells you this by itself; the user didn't type it):\n";

test("a place: taken in, kept while the same, moved to before when it changes, forgotten when off", () => {
  const dir = DIR + "/users/1";
  expect(Senses.show(Senses.load(dir), NOW, TZ)).toBe("");
  expect(Senses.take(dir, {}, NOW)).toBe("Envie place ou events.");
  expect(Senses.take(dir, [], NOW)).toBe("Envie place ou events.");
  expect(Senses.take(dir, { place: { region: "PE" } }, NOW)).toBe("place precisa de city.");
  expect(Senses.take(dir, { place: "Recife" }, NOW)).toBe("place precisa de city.");
  expect(fs.existsSync(dir + "/senses.json")).toBe(false);
  // a city, its names cleaned to one line
  expect(Senses.take(dir, { place: { city: "  Recife\n", region: "Pernambuco", country: "Brasil", lat: -8.05, lon: -34.9 } }, NOW - 3 * DAY)).toBeNull();
  expect(Senses.load(dir).place).toEqual({ city: "Recife", region: "Pernambuco", country: "Brasil", since: NOW - 3 * DAY, at: NOW - 3 * DAY });
  expect(fs.readFileSync(dir + "/senses.json", "utf8")).not.toContain("lat");
  // the same again (its letters' case aside): since stays, at moves
  expect(Senses.take(dir, { place: { city: "recife", region: "Pernambuco", country: "Brasil" } }, NOW - HOUR)).toBeNull();
  expect(Senses.load(dir).place).toEqual({ city: "Recife", region: "Pernambuco", country: "Brasil", since: NOW - 3 * DAY, at: NOW - HOUR });
  expect(Senses.load(dir).before).toBeNull();
  expect(Senses.show(Senses.load(dir), NOW, TZ)).toBe(HEAD + "- Where they are: Recife, Pernambuco, Brasil, since Friday, 2026-12-04.");
  // another city: the one before is kept with when it was last said
  expect(Senses.take(dir, { place: { city: "Lisboa", region: "Lisboa", country: "Portugal" } }, NOW)).toBeNull();
  expect(Senses.load(dir).before).toEqual({ city: "Recife", region: "Pernambuco", country: "Brasil", until: NOW - HOUR });
  expect(Senses.show(Senses.load(dir), NOW + HOUR, TZ)).toBe(HEAD + "- Where they are: Lisboa, Portugal, since Monday, 2026-12-07. Before that: Recife, Pernambuco, Brasil.");
  // not confirmed for days: last seen; for a month: nothing
  expect(Senses.show(Senses.load(dir), NOW + 5 * DAY, TZ)).toBe(HEAD + "- Where they were last seen: Lisboa, Portugal, on Monday, 2026-12-07 (the phone hasn't said since).");
  expect(Senses.show(Senses.load(dir), NOW + 31 * DAY, TZ)).toBe("");
  // turned off: gone, with what was before
  expect(Senses.take(dir, { place: null }, NOW)).toBeNull();
  expect(Senses.load(dir).place).toBeNull();
  expect(Senses.load(dir).before).toBeNull();
  expect(Senses.show(Senses.load(dir), NOW, TZ)).toBe("");
});

test("a calendar: cleaned, sorted, capped, read in the user's zone, stale in days", () => {
  const dir = DIR + "/users/2";
  expect(Senses.take(dir, { events: "x" }, NOW)).toBe("events precisa ser uma lista.");
  expect(Senses.take(dir, { events: [] }, NOW)).toBeNull();
  expect(Senses.show(Senses.load(dir), NOW, TZ)).toBe(HEAD + "- Their calendar: nothing in the next 7 days.");
  const events = [
    { title: "Jantar com a Ana", start: NOW + 2 * DAY + 8 * HOUR, end: NOW + 2 * DAY + 10 * HOUR, where: "Casa" },
    { title: "Reunião  com\no João", start: NOW + 3 * HOUR, end: NOW + 4 * HOUR, where: "Escritório", attendees: ["x"], description: "segredo" },
    // all day: UTC midnights, a day of the user's own calendar
    { title: "Aniversário da Ana", start: Date.UTC(2026, 11, 8), end: Date.UTC(2026, 11, 9), all_day: true },
    { title: "Férias", start: Date.UTC(2026, 11, 12), end: Date.UTC(2026, 11, 15), all_day: true, where: "Lisboa" },
    { title: "Virada de noite", start: NOW + 10 * HOUR, end: NOW + 15 * HOUR },
    { title: "Lembrete", start: NOW + DAY, end: NOW + DAY },
    // dropped: no title, no time, ended long ago, too far ahead, backwards
    { title: "", start: NOW + HOUR, end: NOW + 2 * HOUR },
    { title: "Sem hora" },
    { title: "Semana passada", start: NOW - 8 * DAY, end: NOW - 8 * DAY + HOUR },
    { title: "Ano que vem", start: NOW + 200 * DAY, end: NOW + 200 * DAY + HOUR },
    { title: "Ao contrário", start: NOW + 2 * HOUR, end: NOW + HOUR },
    // kept but past the 7 days shown
    { title: "Dentista", start: NOW + 9 * DAY, end: NOW + 9 * DAY + HOUR },
  ];
  expect(Senses.take(dir, { events }, NOW)).toBeNull();
  const kept = Senses.load(dir).events!;
  expect(kept.map((e) => e.title)).toEqual(["Reunião com o João", "Aniversário da Ana", "Virada de noite", "Lembrete", "Jantar com a Ana", "Férias", "Dentista"]);
  expect(kept[0]).toEqual({ title: "Reunião com o João", start: NOW + 3 * HOUR, end: NOW + 4 * HOUR, all_day: false, where: "Escritório" });
  expect(fs.readFileSync(dir + "/senses.json", "utf8")).not.toContain("segredo");
  expect(Senses.show(Senses.load(dir), NOW, TZ)).toBe(HEAD + [
    "- Their calendar, next 7 days:",
    "  - Monday, 2026-12-07 15:00 to 16:00: Reunião com o João (Escritório)",
    "  - Monday, 2026-12-07 22:00 to Tuesday, 2026-12-08 03:00: Virada de noite",
    "  - Tuesday, 2026-12-08, all day: Aniversário da Ana",
    "  - Tuesday, 2026-12-08 12:00: Lembrete",
    "  - Wednesday, 2026-12-09 20:00 to 22:00: Jantar com a Ana (Casa)",
    "  - Saturday, 2026-12-12 to Monday, 2026-12-14, all day: Férias (Lisboa)",
  ].join("\n"));
  // what ended is no longer said; an all-day one lasts till the user's own midnight
  const late = Senses.show(Senses.load(dir), Date.UTC(2026, 11, 9, 2, 30), TZ);
  expect(late).toContain("all day: Aniversário da Ana");
  expect(late).not.toContain("Reunião");
  expect(Senses.show(Senses.load(dir), Date.UTC(2026, 11, 9, 3, 30), TZ)).not.toContain("Aniversário");
  // a calendar not read for days is not shown
  expect(Senses.show(Senses.load(dir), NOW + 4 * DAY, TZ)).toBe("");
  // capped
  const many = Array.from({ length: 60 }, (_, i) => ({ title: "E" + i, start: NOW + (i + 1) * HOUR, end: NOW + (i + 2) * HOUR }));
  expect(Senses.take(dir, { events: many }, NOW)).toBeNull();
  expect(Senses.load(dir).events!.length).toBe(40);
  expect(Senses.show(Senses.load(dir), NOW, TZ).split("\n").length).toBe(22);
  expect(Senses.take(dir, { events: [{ title: "x".repeat(500), start: NOW + HOUR, end: NOW + 2 * HOUR }] }, NOW)).toBeNull();
  expect(Senses.load(dir).events![0].title.length).toBe(120);
  // turned off
  expect(Senses.take(dir, { events: null }, NOW)).toBeNull();
  expect(Senses.load(dir).events).toBeNull();
  expect(Senses.show(Senses.load(dir), NOW, TZ)).toBe("");
});

test("place and calendar together, each left as it is when the other is sent", () => {
  const dir = DIR + "/users/3";
  expect(Senses.take(dir, { place: { city: "Olinda", region: "Pernambuco", country: "Brasil" } }, NOW)).toBeNull();
  expect(Senses.take(dir, { events: [{ title: "Feira", start: NOW + HOUR, end: NOW + 2 * HOUR }] }, NOW)).toBeNull();
  expect(Senses.load(dir).place?.city).toBe("Olinda");
  expect(Senses.take(dir, { place: { city: "Olinda", region: "Pernambuco", country: "Brasil" } }, NOW + HOUR / 2)).toBeNull();
  expect(Senses.load(dir).events?.length).toBe(1);
  expect(Senses.show(Senses.load(dir), NOW + HOUR / 2, TZ)).toBe(HEAD + "- Where they are: Olinda, Pernambuco, Brasil, since Monday, 2026-12-07.\n- Their calendar, next 7 days:\n  - Monday, 2026-12-07 13:00 to 14:00: Feira");
  // a file that isn't one: nothing told
  fs.writeFileSync(dir + "/senses.json", "{not json");
  expect(Senses.load(dir)).toEqual({ place: null, before: null, events: null, events_at: 0 });
});

test("Senses.http: a session's own, JSON by POST, nothing else", async () => {
  const user = { id: "7", name: "maria" } as any;
  const post = (body: unknown, type = "application/json", path = "/api/senses", method = "POST") =>
    new Request("http://127.0.0.1" + path, { method, headers: method === "POST" ? { "content-type": type } : {}, body: method === "POST" ? JSON.stringify(body) : undefined });
  expect(await Senses.http(post({ place: { city: "Natal" } }), null)).toBeNull();
  expect(await Senses.http(post({ place: { city: "Natal" } }, "application/json", "/api/sensesx"), user)).toBeNull();
  expect(await Senses.http(post({ place: { city: "Natal" } }, "text/plain"), user)).toBeNull();
  expect(await Senses.http(post(null, "", "/api/senses", "GET"), user)).toBeNull();
  const bad = await Senses.http(post({ place: {} }), user);
  expect(bad!.status).toBe(400);
  expect(await bad!.json()).toEqual({ error: "place precisa de city." });
  const ok = await Senses.http(post({ place: { city: "Natal", region: "Rio Grande do Norte", country: "Brasil" } }), user);
  expect(await ok!.json()).toEqual({ ok: true });
  expect(Senses.load(Senses.dir("7")).place?.city).toBe("Natal");
  expect(Senses.load(Senses.dir("8")).place).toBeNull();
});
