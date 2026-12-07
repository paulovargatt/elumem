// Recall test
// ===========
// `bun test --isolate Recall.test.ts`. The chat asked by its words and by
// its days (Recall.ts): what people wrote is found whatever its case,
// accents or age, a long word with its longer forms, quoted words
// together, in the user's days; tool calls and their output never bury
// it, nor does the question being answered; nothing typed breaks the search; a day lists its messages by the
// user's zone, or names the nearest that have some. The index follows
// the chat, and one lost, outdated or broken is made anew. The agent
// reaches it as two tools (Skills.ts), the night's reflection too.

import { afterAll, expect, test } from "bun:test";
import { Database } from "bun:sqlite";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-recall-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { AskAI } = await import("./AskAI.ts");
const { Disk } = await import("./Disk.ts");
const { Memory } = await import("./Memory.ts");
const { Recall } = await import("./Recall.ts");
const { Skills } = await import("./Skills.ts");
const { Tools } = await import("./Tools.ts");

// no summary reaches a vendor
AskAI.ask = ((ask: any, on: any) => AskAI.tie(on, ask.bill, () => {}, () => {})[0]) as any;

const cloud = Cloud.open(() => {}, () => {}, async () => null);
const SP = "America/Sao_Paulo";

// a chat of two days in March 2026 (São Paulo is UTC-3): what was said,
// a tool call and its output, an imported AI's reply, a message late on
// the 5th there, already the 6th in UTC, and the question at hand
const dir = DIR + "/users/chat";
fs.mkdirSync(dir, { recursive: true });
const mem = Memory.load(dir, () => ({}) as any);
Memory.push(mem, [
  { kind: "user", text: "Bom dia! O João indicou o restaurante Fogo de Chão para o aniversário da Lúcia.", date: "2026-03-03T14:20:00.000Z" },
  { kind: "unii", text: "Anotado: restaurante Fogo de Chão, indicação do João.", date: "2026-03-03T14:20:30.000Z" },
  { kind: "tool", text: "web_search {\"query\":\"Fogo de Chão Recife restaurante\"}", date: "2026-03-03T14:21:00.000Z" },
  { kind: "echo", text: "Fogo de Chão Recife: restaurante, Av. Boa Viagem. Aberto todos os dias.", date: "2026-03-03T14:21:05.000Z" },
  { kind: "user", text: "Comprei pão na padaria nova.\nO pão de queijo estava ótimo.", date: "2026-03-05T12:00:00.000Z" },
  { kind: "user", text: "As padarias do bairro fecham cedo.", date: "2026-03-05T12:05:00.000Z" },
  { kind: "unii", text: "Padarias costumam abrir às seis.", date: "2026-03-05T12:06:00.000Z", imported: true },
  { kind: "user", text: "Sonhei com a padaria.", date: "2026-03-06T02:30:00.000Z" },
  { kind: "user", text: "Qual era mesmo o restaurante do João?", date: "2026-03-06T15:00:00.000Z" },
]);

afterAll(() => {
  Memory.stop(mem);
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const find = async (query: string, more: object = {}, tz = SP) => (await Recall.find(mem, tz, { query, ...more })).text;
const ids = (text: string) => text.split("\n").slice(1).map((line) => Number(line.split(" · ")[0]));

test("Recall.find: what people wrote, whatever its case or accents; never a tool's call or output", async () => {
  const text = await find("joao RESTAURANTE");
  expect(text.split("\n")[0]).toBe("2 messages hold all of joao, restaurante (zoom(id, 1) gives one whole):");
  expect(ids(text).sort()).toEqual([0, 1]);
  expect(text).toContain("0 · 2026-03-03 11:20 · user: ");
  expect(text).toContain("1 · 2026-03-03 11:20 · unii: ");
  expect(text).toMatch(/\[João\]/);
  expect(text).toMatch(/\[restaurante\]/);
  // one word; with its accent or without
  expect(ids(await find("Lúcia"))).toEqual([0]);
  expect(ids(await find("lucia"))).toEqual([0]);
  expect((await find("lucia")).split("\n")[0]).toBe("1 message holds lucia (zoom(id, 1) gives one whole):");
  // an imported chat's AI is told apart
  expect(await find("seis")).toContain("6 · 2026-03-05 09:06 · ai: Padarias costumam abrir às [seis].");
  // a line break in a message is none in its excerpt
  expect(await find("ótimo")).toContain("user: Comprei pão na padaria nova. O pão de queijo estava [ótimo].");
  // what only a tool said is not in it
  expect(await find("Viagem")).toBe("Nothing in the chat holds viagem. Try other words for the same thing, or day(date) if you know when.");
  // nor is the question being answered (it holds "restaurante" and "João" too)
  expect(await find("mesmo")).toStartWith("Nothing in the chat holds mesmo.");
});

test("Recall.find: longer forms of a long word, quoted words together, some when none holds all", async () => {
  // padaria: padarias too; pão (short) only itself
  expect(ids(await find("padaria")).sort()).toEqual([4, 5, 6, 7]);
  expect(ids(await find("pão"))).toEqual([4]);
  expect(ids(await find("\"pão de queijo\""))).toEqual([4]);
  expect(await find("\"queijo de pão\"")).toStartWith("Nothing in the chat holds \"queijo de pao\"".replace("pao", "pão"));
  expect(ids(await find("\"fogo de chão\" joão")).sort()).toEqual([0, 1]);
  // none holds both: those with either
  const some = await find("lúcia padaria");
  expect(some.split("\n")[0]).toBe("No message holds all of lúcia, padaria; 5 messages hold some (zoom(id, 1) gives one whole):");
  expect(ids(some).sort()).toEqual([0, 4, 5, 6, 7]);
  expect(await find("xilofone tuba")).toStartWith("Nothing in the chat holds any of xilofone, tuba.");
  // a limit: said so
  const one = await find("padaria", { limit: 1 });
  expect(one.split("\n")[0]).toBe("4 messages hold padaria, the best 1 here (zoom(id, 1) gives one whole):");
  expect(ids(one).length).toBe(1);
});

test("Recall.find: nothing typed breaks it; days are the user's", async () => {
  for (const query of ["a:b (c) -d \"", "AND OR NOT *", "pão* ^ + {x}", "NEAR(joão lúcia)", "'; drop table msgs; --"]) {
    const out = await Recall.find(mem, SP, { query });
    expect(typeof out.text).toBe("string");
    expect(out.fail).toBe(false);
  }
  expect(await Recall.find(mem, SP, { query: " ?! " })).toMatchObject({ fail: true });
  expect(await Recall.find(mem, SP, { query: "\"\"" })).toMatchObject({ fail: true });
  expect(await Recall.find(mem, SP, { query: undefined as any })).toMatchObject({ fail: true });
  // the 5th in São Paulo ends at 03:00 UTC of the 6th
  expect(ids(await find("padaria", { from: "2026-03-05", to: "2026-03-05" })).sort()).toEqual([4, 5, 6, 7]);
  expect(ids(await find("padaria", { to: "2026-03-05" }, "UTC")).sort()).toEqual([4, 5, 6]);
  expect(ids(await find("padaria", { from: "2026-03-06" }, "UTC"))).toEqual([7]);
  expect(await find("padaria", { from: "2026-03-06" })).toStartWith("Nothing in the chat in those days holds padaria.");
  expect(await find("joão", { to: "2026-03-03" })).toStartWith("2 messages hold joão in those days");
  expect(await Recall.find(mem, SP, { query: "x", from: "ontem" })).toMatchObject({ fail: true });
  expect(await Recall.find(mem, SP, { query: "x", from: "2026-03-06", to: "2026-03-05" })).toEqual({ text: "`from` is after `to`.", fail: true });
});

test("Recall.day: a day's messages by the user's zone, or the nearest days that have some", async () => {
  const day = async (date: any, tz = SP) => (await Recall.day(mem, tz, date)).text;
  expect(await day("2026-03-05")).toBe([
    "Thursday, 2026-03-05: 4 messages, ids 4-7. The user's (3), each one's start:",
    "4|Comprei pão na padaria nova. O pão de queijo estava ótimo.",
    "5|As padarias do bairro fecham cedo.",
    "7|Sonhei com a padaria.",
    "zoom(id, 1) gives one whole, and the ones after it are the replies.",
  ].join("\n"));
  expect(await day("2026-03-05", "UTC")).toStartWith("Thursday, 2026-03-05: 3 messages, ids 4-6. The user's (2)");
  expect(await day("2026-03-06", "UTC")).toStartWith("Friday, 2026-03-06: 2 messages, ids 7-8. The user's (2)");
  expect(await day("2026-03-03")).toStartWith("Tuesday, 2026-03-03: 4 messages, ids 0-3. The user's (1), each one's start:\n0|Bom dia! O João indicou");
  expect(await day("2026-03-04")).toBe("Nothing was said on Wednesday, 2026-03-04. The nearest days with messages: 2026-03-03 before, 2026-03-05 after.");
  expect(await day("2025-03-03")).toBe("Nothing was said on Monday, 2025-03-03. The nearest days with messages: 2026-03-03 after.");
  for (const bad of ["ontem", "2026-02-30", "2026-3-5", undefined]) {
    expect(await Recall.day(mem, SP, bad as any)).toMatchObject({ fail: true });
  }
});

test("Recall: the index follows the chat, and one lost, outdated or broken is made anew", async () => {
  // searches at once wait their turn
  const at_once = await Promise.all([find("padaria"), find("joão"), Recall.day(mem, SP, "2026-03-05")]);
  expect(ids(at_once[0]).length).toBe(4);
  expect(ids(at_once[1]).length).toBe(2);
  // messages since: found, and the question of before with them
  Memory.push(mem, [
    { kind: "user", text: "Marquei o dentista para sexta.", date: "2026-03-07T15:00:00.000Z" },
    { kind: "user", text: "O que eu marquei?", date: "2026-03-07T15:01:00.000Z" },
  ]);
  expect(ids(await find("dentista"))).toEqual([9]);
  expect(ids(await find("mesmo"))).toEqual([8]);
  const rows = () => {
    const db = new Database(dir + "/recall.db", { readonly: true });
    const n = (db.query("select count(*) n from msgs").get() as any).n;
    const words = (db.query("select count(*) n from words").get() as any).n;
    db.close();
    return [n, words];
  };
  // all eleven are in it, nine with their words (not the tool's two)
  expect(rows()).toEqual([11, 9]);
  // lost
  fs.rmSync(dir + "/recall.db");
  expect(ids(await find("dentista"))).toEqual([9]);
  expect(rows()).toEqual([11, 9]);
  // of another version
  const old = new Database(dir + "/recall.db");
  old.exec("pragma user_version = 0; delete from msgs where id > 2");
  old.close();
  expect(ids(await find("dentista"))).toEqual([9]);
  expect(rows()).toEqual([11, 9]);
  // ahead of its chat (the chat was put back from a copy)
  const ahead = new Database(dir + "/recall.db");
  ahead.exec("insert into msgs (id, at, kind) values (50, 0, 'user')");
  ahead.close();
  expect(ids(await find("dentista"))).toEqual([9]);
  expect(rows()).toEqual([11, 9]);
  // broken
  await Disk.synced();
  fs.writeFileSync(dir + "/recall.db", "not a database, not at all, however long this line of text may be");
  const errors: string[] = [];
  const error = console.error;
  console.error = (text: string) => String(text).startsWith("recall:") && errors.push(String(text));
  expect(ids(await find("dentista"))).toEqual([9]);
  console.error = error;
  expect(errors.length).toBe(1);
  expect(errors[0]).toContain("made anew");
  expect(rows()).toEqual([11, 9]);
});

test("Skills: recall and day are the agent's and the night's, where the chat's memory is at hand", async () => {
  const m = Access.create(cloud, { login: "rita" }) as any;
  const names = (skill: any) => [skill.specs.map((s: any) => s.name), skill.night.map((s: any) => s.name)];
  expect(names(Skills.of(cloud, m.id, dir))).toEqual([["profile", "self", "remind", "reminders", "unremind", "page", "pages", "event", "alarm", "offer", "todo", "done"], ["profile", "self", "remind", "reminders", "offer", "todo", "done", "morning"]]);
  const skill = Skills.of(cloud, m.id, dir, mem);
  expect(names(skill)).toEqual([["profile", "self", "remind", "reminders", "unremind", "page", "pages", "event", "alarm", "offer", "todo", "done", "recall", "day"], ["profile", "self", "remind", "reminders", "offer", "todo", "done", "morning", "recall", "day"]]);
  expect(Skills.call(cloud, m.id, dir, "recall", { query: "x" })).toEqual({ text: "No tool recall.", fail: true });
  // through the tools, as a call of the master's reaches them
  const hooks: any = { push: () => {}, on: () => {}, report: () => {}, change: () => {}, pick: () => ({}), halt: () => new AbortController().signal, skills: skill };
  const tools = Tools.serve(mem, hooks);
  const signal = new AbortController().signal;
  const found = await Tools.call(tools, "main", "recall", { query: "restaurante João", limit: 3 }, signal, "1");
  expect(found.fail).toBe(false);
  expect(found.text).toStartWith("3 messages hold all of restaurante, joão (zoom(id, 1) gives one whole):");
  const day = await Tools.call(tools, "main", "day", { date: "2026-03-07" }, signal, "2");
  expect(day.text).toStartWith("Saturday, 2026-03-07: 2 messages, ids 9-10. The user's (2), each one's start:\n9|Marquei o dentista para sexta.");
  // the user's zone is the one their app told
  const { Remind } = await import("./Remind.ts");
  Remind.zone_set(cloud, m.id, "UTC");
  expect((await Tools.call(tools, "main", "day", { date: "2026-03-06" }, signal, "3")).text).toStartWith("Friday, 2026-03-06: 2 messages, ids 7-8.");
  Tools.close(tools);
});
