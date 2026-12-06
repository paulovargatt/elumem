// Settings test
// =============
// `bun test --isolate Settings.test.ts`. Unattached, a snapshot follows
// live config and leaves it be; attached, a write round-trips, a deleted
// key falls back to the environment as the first attach found it, a bad
// change (any of a batch) writes nothing, secrets leave only masked, each
// reload mirrors into Config's objects (an open chat on config's own
// pick keeping its model), the transcriber resolves `auto`
// by the keys, and another connection's write is seen within a second.

import { expect, setSystemTime, test } from "bun:test";
import { Database } from "bun:sqlite";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-settings-");

process.env.UNII_DIR = DIR;
process.env.ANTHROPIC_API_KEY = "sk-ant-env-0000aaaa";
delete process.env.OPENROUTER_API_KEY;
delete process.env.OPENAI_API_KEY;

const config = await import("./Config.ts");
const { Settings } = await import("./Settings.ts");
const { Disk } = await import("./Disk.ts");

const OR_KEY = "sk-or-v1-0123456789abcdef";
const AN_KEY = "sk-ant-api03-painel-9999zzzz";

// what config holds, to see it untouched
function held(): string {
  return JSON.stringify({ keys: config.KEYS, offer: config.OFFER, pick: config.PICK, compactor: config.COMPACTOR });
}

function rows(db: Database): unknown[] {
  return db.query("select key, value, by from settings order by key").all();
}

test("unattached: live config.KEYS, never written", () => {
  expect(config.KEYS.anthropic).toBe("sk-ant-env-0000aaaa");
  expect(process.env.ANTHROPIC_API_KEY).toBeUndefined();
  const before = held();
  expect(Settings.get().keys.anthropic).toBe("sk-ant-env-0000aaaa");
  config.KEYS.anthropic = "test";
  const s = Settings.get();
  expect(s.keys.anthropic).toBe("test");
  expect(s.sources).toEqual({ anthropic: "env", openrouter: "none", openai: "none" });
  expect(s.mode).toBe("anthropic");
  expect(s.voice).toBe("off");
  config.KEYS.openai = "sk-openai-1";
  expect(Settings.get().voice).toBe("openai:gpt-transcribe");
  config.KEYS.openrouter = "sk-or-1";
  expect(Settings.get().voice).toBe("openrouter:openai/gpt-transcribe");
  expect(Settings.get().fcm.package).toBe("com.paulo.elumem");
  expect(Settings.set({ "provider.mode": "openrouter" }, "x")).toEqual({ error: expect.any(String) });
  config.KEYS.anthropic = "sk-ant-env-0000aaaa";
  config.KEYS.openai = "";
  config.KEYS.openrouter = "";
  expect(held()).toBe(before);
});

const db = new Database(":memory:");

test("attach + set round trip; a deleted key falls back to the env", () => {
  Settings.attach(db);
  Settings.attach(db);
  expect(Settings.get().keys.anthropic).toBe("sk-ant-env-0000aaaa");
  expect(Settings.set({ "provider.mode": "openrouter", "key.openrouter": "  " + OR_KEY + "\n" }, "paulo")).toBeNull();
  const s = Settings.get();
  expect(s.mode).toBe("openrouter");
  expect(s.keys.openrouter).toBe(OR_KEY);
  expect(s.sources.openrouter).toBe("painel");
  expect(config.KEYS.openrouter).toBe(OR_KEY);
  expect(rows(db)).toEqual([{ key: "key.openrouter", value: OR_KEY, by: "paulo" }, { key: "provider.mode", value: "openrouter", by: "paulo" }]);

  expect(Settings.set({ "key.anthropic": AN_KEY }, "paulo")).toBeNull();
  expect(Settings.get().keys.anthropic).toBe(AN_KEY);
  expect(Settings.get().sources.anthropic).toBe("painel");
  expect(config.KEYS.anthropic).toBe(AN_KEY);
  expect(Settings.set({ "key.anthropic": null }, "paulo")).toBeNull();
  expect(Settings.get().keys.anthropic).toBe("sk-ant-env-0000aaaa");
  expect(Settings.get().sources.anthropic).toBe("env");
  expect(config.KEYS.anthropic).toBe("sk-ant-env-0000aaaa");
  expect(Settings.set({ "key.anthropic": AN_KEY }, "paulo")).toBeNull();
  expect(Settings.set({ "key.anthropic": "" }, "paulo")).toBeNull();
  expect(Settings.get().keys.anthropic).toBe("sk-ant-env-0000aaaa");
  expect(Settings.set({ "key.anthropic": AN_KEY }, "paulo")).toBeNull();
  expect(Settings.set({ "key.anthropic": " \n " }, "paulo")).toBeNull();
  expect(Settings.get().keys.anthropic).toBe("sk-ant-env-0000aaaa");
  expect(rows(db).some((r: any) => r.key === "key.anthropic")).toBe(false);

  expect(Settings.set({ "openrouter.pin": "0", "openrouter.web": "off", "openrouter.slugs": '{"claude-opus-5-5":"anthropic/claude-opus-5.5[1m]"}' }, "paulo")).toBeNull();
  expect(Settings.get()).toMatchObject({ pin: false, web: "off", slugs: { "claude-opus-5-5": "anthropic/claude-opus-5.5[1m]" } });
  expect(Settings.set({ "limit.default_micros": "5000000", "fx.brl": "5,4", "fcm.package": "com.example.app", "fcm.style": "data" }, "paulo")).toBeNull();
  expect(Settings.get()).toMatchObject({ limit: 5000000, fx_brl: 5.4, fcm: { package: "com.example.app", style: "data" } });
  expect(Settings.set({ "limit.default_micros": "-1", "fx.brl": null, "fcm.package": null }, "paulo")).toBeNull();
  expect(Settings.get()).toMatchObject({ limit: null, fx_brl: null, fcm: { package: "com.paulo.elumem" } });
});

test("a bad change writes nothing, the good ones of its batch neither", () => {
  const before = rows(db);
  const bad: Array<Record<string, string | null>> = [
    { "provider.mode": "azure" },
    { "key.openrouter": "sk-or v1" },
    { "provider.mode": "anthropic", "key.openai": "a b" },
    { "models.offer": "haiku-5.5,sonnet-5.5", "models.pick": "claude-api:opus-5.5:medium:slow" },
    { "models.offer": "haiku-5.5" },
    { "models.offer": "gpt-6-luna" },
    { "models.pick": "claude-api:haiku-5.5:medium:fast" },
    { "nope": "1" },
    { "openrouter.slugs": "{bad" },
    { "openrouter.slugs": '{"claude-opus-5-5":"Anthropic Opus"}' },
    { "openrouter.slugs": "[]" },
    { "openrouter.pin": "yes" },
    { "voice.transcriber": "openrouter:openai/whisper-9" },
    { "limit.default_micros": "-2" },
    { "limit.default_micros": "1.5" },
    { "fx.brl": "0" },
    { "fcm.package": "1bad" },
    { "fcm.service_account": "{not json" },
    { "key.anthropic": "x".repeat(513) },
  ];
  for (const change of bad) {
    const out = Settings.set(change, "paulo");
    expect(out).toEqual({ error: expect.any(String) });
    expect(out!.error.length).toBeGreaterThan(5);
    expect(rows(db)).toEqual(before);
  }
  expect(Settings.set({ "key.openrouter": "sk-or v1" }, "paulo")).toEqual({ error: "Chave inválida: não pode ter espaços." });
  expect(Settings.set({ "models.offer": "haiku-5.5", "models.pick": "claude-api:opus-5.5:medium:slow" }, "paulo")).toEqual({ error: "O modelo padrão precisa estar entre os oferecidos." });
});

test("the admin view never holds a secret", () => {
  const account = JSON.stringify({ type: "service_account", client_email: "push@elumem.iam.gserviceaccount.com", private_key_id: "abcdef0123456789", private_key: "-----BEGIN PRIVATE KEY-----\nSECRETSECRET\n-----END PRIVATE KEY-----\n" });
  expect(Settings.set({ "key.anthropic": AN_KEY, "key.openai": "sk-proj-openai-5555wxyz", "fcm.service_account": account }, "paulo")).toBeNull();
  const view = Settings.admin();
  const json = JSON.stringify(view);
  for (const secret of [OR_KEY, AN_KEY, "sk-proj-openai-5555wxyz", "SECRETSECRET", "abcdef0123456789", "0123456789abcdef"]) {
    expect(json.includes(secret)).toBe(false);
  }
  expect(view.keys.openrouter).toEqual({ set: true, source: "painel", hint: "sk-or-…cdef" });
  expect(view.keys.anthropic.hint).toBe("sk-ant-…zzzz");
  expect(view.fcm.service_account).toMatchObject({ set: true, client_email: "push@elumem.iam.gserviceaccount.com" });
  expect(Settings.mask("short-key")).toBe("••••");
  expect(Settings.mask("abcdefghijklmnop")).toBe("…mnop");
  expect(Settings.mask("abcd-efgh-ijkl")).toBe("…ijkl");
  expect(Settings.set({ "key.anthropic": null, "key.openai": null, "fcm.service_account": null }, "paulo")).toBeNull();
  expect(Settings.admin().keys.openai).toEqual({ set: false, source: "none", hint: "" });
});

test("each reload mirrors into Config's objects", () => {
  const models = config.OFFER.models;
  const pick = config.PICK;
  expect(Settings.set({ "models.offer": "opus-5.5, haiku-5.5", "models.pick": "claude-api:opus-5.5:high:fast", "models.compactor": "claude-api:sonnet-5.5:low:slow" }, "paulo")).toBeNull();
  expect(config.OFFER.models).toBe(models);
  expect(config.OFFER.models).toEqual(["opus-5.5", "haiku-5.5"]);
  expect(config.PICK).toBe(pick);
  expect(config.PICK).toEqual({ vendor: "claude-api", model: "opus-5.5", effort: "high", speed: "fast" });
  expect(config.COMPACTOR).toEqual({ vendor: "claude-api", model: "sonnet-5.5", effort: "low", speed: "slow" });
  expect(Settings.get().models).toEqual({ offer: ["opus-5.5", "haiku-5.5"], pick: "claude-api:opus-5.5:high:fast", compactor: "claude-api:sonnet-5.5:low:slow" });
  expect(Settings.set({ "models.offer": null, "models.pick": null, "models.compactor": null }, "paulo")).toBeNull();
  expect(config.OFFER.models).toEqual(["opus-5.5", "sonnet-5.5", "haiku-5.5", "gpt-6-luna", "gpt-6.1-sol", "gpt-6-astra"]);
  expect(config.PICK).toEqual({ vendor: "claude-api", model: "sonnet-5.5", effort: "medium", speed: "slow" });
  expect(config.COMPACTOR).toEqual({ vendor: "claude-api", model: "haiku-5.5", effort: "high", speed: "slow" });
});

test("a new default moves no open chat, even one on config's own pick", async () => {
  const { Pick } = await import("./Pick.ts");
  expect(Settings.set({ "models.offer": "sonnet-5.5, haiku-5.5", "models.pick": "claude-api:sonnet-5.5:medium:slow" }, "paulo")).toBeNull();
  // a chat saved on Opus, no longer offered, opens on the default: Pick.load
  // gives config.PICK itself, and Chat.open saves it as the memory's
  const pick = Pick.load({ vendor: "claude-api", model: "opus-5.5", effort: "high", speed: "slow" }, config.OFFER, config.PICK);
  expect(pick).toBe(config.PICK);
  const chat = { pick, mem: { pick: pick as object | null } };
  const mine = { pick: Pick.load(null, config.OFFER, config.PICK), mem: { pick: null } };
  Settings.loaded(new Map<string, unknown>([["1", chat], ["2", mine], ["3", null]]));
  expect(Settings.set({ "models.pick": "claude-api:haiku-5.5:low:slow" }, "paulo")).toBeNull();
  expect(config.PICK).toEqual({ vendor: "claude-api", model: "haiku-5.5", effort: "low", speed: "slow" });
  expect(chat.pick).not.toBe(config.PICK);
  expect(chat.pick).toEqual({ vendor: "claude-api", model: "sonnet-5.5", effort: "medium", speed: "slow" });
  expect(chat.mem.pick).toBe(chat.pick);
  expect(mine.pick).toEqual({ vendor: "claude-api", model: "sonnet-5.5", effort: "medium", speed: "slow" });
  // a chat opened after takes the new default
  expect(Pick.load(null, config.OFFER, config.PICK).model).toBe("haiku-5.5");
  expect(Settings.set({ "models.offer": null, "models.pick": null }, "paulo")).toBeNull();
  expect(chat.pick.model).toBe("sonnet-5.5");
});

test("auto voice follows the keys; a set one stays", () => {
  expect(Settings.get().voice_set).toBe("auto");
  expect(Settings.get().voice).toBe("openrouter:openai/gpt-transcribe");
  expect(Settings.set({ "key.openrouter": null, "key.openai": "sk-openai-key-1234" }, "paulo")).toBeNull();
  expect(Settings.get().voice).toBe("openai:gpt-transcribe");
  expect(Settings.set({ "key.openai": null }, "paulo")).toBeNull();
  expect(Settings.get().voice).toBe("off");
  expect(Settings.set({ "voice.transcriber": "openrouter:openai/whisper-large-v3-turbo" }, "paulo")).toBeNull();
  expect(Settings.get()).toMatchObject({ voice: "openrouter:openai/whisper-large-v3-turbo", voice_set: "openrouter:openai/whisper-large-v3-turbo" });
  expect(Settings.set({ "voice.transcriber": "off", "key.openrouter": OR_KEY }, "paulo")).toBeNull();
  expect(Settings.get().voice).toBe("off");
  expect(Settings.VOICES.every((v) => Settings.set({ "voice.transcriber": v }, "paulo") === null)).toBe(true);
});

test("another connection's write is seen within a second", () => {
  const file = DIR + "/cloud.db";
  const a = Disk.db(file);
  const b = Disk.db(file);
  const t = Date.UTC(2026, 11, 6, 12);
  setSystemTime(t);
  try {
    Settings.attach(a);
    expect(Settings.get().mode).toBe("anthropic");
    b.query("insert into settings (key, value, at, by) values ('provider.mode', 'openrouter', 0, 'b')").run();
    b.query("insert into settings (key, value, at, by) values ('key.openrouter', ?, 0, 'b')").run(OR_KEY);
    setSystemTime(t + 500);
    expect(Settings.get().mode).toBe("anthropic");
    setSystemTime(t + 1000);
    expect(Settings.get().mode).toBe("openrouter");
    expect(config.KEYS.openrouter).toBe(OR_KEY);

    // a broken handle: the last snapshot, no throw
    const logged: string[] = [];
    const error = console.error;
    console.error = (...args: unknown[]) => logged.push(args.join(" "));
    a.close();
    setSystemTime(t + 3000);
    expect(Settings.get().mode).toBe("openrouter");
    setSystemTime(t + 5000);
    expect(Settings.get().mode).toBe("openrouter");
    console.error = error;
    expect(logged).toHaveLength(1);
  } finally {
    setSystemTime();
    b.close();
  }
});
