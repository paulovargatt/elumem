// Settings
// ========
// What the admin sets at runtime (Admin.ts): the provider's mode, the API
// keys, OpenRouter's options, the transcriber, the models offered and the
// defaults, the default monthly limit, push's files. A row per key in
// cloud.db's `settings`; a key with no row falls back: a secret to the
// environment (config.KEYS as the first attach found it), the rest to
// config or a constant. A process keeps a snapshot and, past a second,
// asks `pragma data_version` whether another connection wrote (a worker
// sees the admin's change within a second); its own writes reload at
// once. Each reload mirrors into Config's objects (KEYS, OFFER.models,
// PICK, COMPACTOR), which Agent, OpenAI and Server read per use, so a
// change applies to the next call with no edit there (a chat open on
// PICK itself gets its own copy first: a new default moves no open
// chat). Unattached (tests, tools) a snapshot is built from live config
// each time and config is never touched. A secret leaves only masked.

import type { Database } from "bun:sqlite";
import { LABELS, Pick, type Offer } from "./Pick.ts";
import * as config from "./Config.ts";

// Types
// =====

export type Mode = "anthropic" | "openrouter";

export type Web = "anthropic" | "openrouter" | "off";

// where a secret comes from: the admin page, the environment, nowhere
export type Source = "painel" | "env" | "none";

export type Snapshot = {
  mode       : Mode;
  keys       : { anthropic: string; openrouter: string; openai: string };   // effective: db ?? env
  sources    : { anthropic: Source; openrouter: Source; openai: Source };
  pin        : boolean;                       // OpenRouter: provider.only ["anthropic"]
  web        : Web;                           // OpenRouter web search mapping
  slugs      : Record<string, string>;        // admin overrides, logical id -> OpenRouter slug
  voice      : string;                        // effective transcriber: "off" | "openai:gpt-transcribe" | "openrouter:<slug>"
  voice_set  : string;                        // as stored: "auto" | one of the above
  models     : { offer: string[]; pick: string; compactor: string };       // labels; pick labels "claude-api:sonnet-5.5:medium:slow"
  limit      : number | null;                 // default monthly micro-USD; null = unlimited (stored -1)
  fx_brl     : number | null;
  fcm        : { service_account: string; google_services: string; package: string; style: "notification" | "data" };
  at         : number;                        // when loaded
};

// a secret as the admin page sees it
export type Secret = { set: boolean; source: Source; hint: string };

// GET /api/admin/settings: the snapshot, secrets masked, and the choices
export type AdminView = {
  mode      : Mode;
  keys      : { anthropic: Secret; openrouter: Secret; openai: Secret };
  pin       : boolean;
  web       : Web;
  slugs     : Record<string, string>;
  voice     : string;
  voice_set : string;
  voices    : string[];
  models    : { offer: string[]; pick: string; compactor: string; labels: string[] };
  limit     : number | null;
  fx_brl    : number | null;
  fcm       : {
    service_account : Secret & { client_email: string | null; key_id: string | null };
    google_services : string;
    package         : string;
    style           : "notification" | "data";
  };
  at        : number;
};

// what a key falls back to, taken at the first attach (before any mirror)
type Defaults = { keys: Snapshot["keys"]; offer: string[]; pick: string; compactor: string };

// the snapshot kept: the handle's data_version it was read at, when that
// was last asked
type Memo = { db: Database; snap: Snapshot; version: number; checked: number };

// Constants
// =========

const TABLE = `
create table if not exists settings (
  key   text primary key,
  value text not null,
  at    integer not null,
  by    text not null default ''
);
`;

const SECRETS = ["anthropic", "openrouter", "openai"] as const;

const MODES = ["anthropic", "openrouter"];
const WEBS  = ["anthropic", "openrouter", "off"];
const STYLES = ["notification", "data"];

const PACKAGE = "com.paulo.elumem";

// how often a snapshot asks whether another process wrote
const FRESH = 1000;

const SLUG  = /^[a-z0-9-]+\/[a-z0-9.\-:\[\]]+$/;
const PKG   = /^[a-zA-Z][\w.]{2,100}$/;

// the keys the admin may set, each with its check: an error, or the value
// as stored
const CHECKS: Record<string, (v: string) => string | { error: string }> = {
  "provider.mode"        : (v) => (MODES.includes(v) ? v : { error: "Modo inválido: use anthropic ou openrouter." }),
  "key.anthropic"        : settings_secret,
  "key.openrouter"       : settings_secret,
  "key.openai"           : settings_secret,
  "openrouter.pin"       : (v) => (v === "1" || v === "0" ? v : { error: "Fixar provedor: use 1 ou 0." }),
  "openrouter.web"       : (v) => (WEBS.includes(v) ? v : { error: "Busca na web: use anthropic, openrouter ou off." }),
  "openrouter.slugs"     : settings_slugs,
  "voice.transcriber"    : (v) => (v === "auto" || v === "off" || Settings.VOICES.includes(v) ? v : { error: "Transcrição inválida: " + v + "." }),
  "models.offer"         : settings_offer,
  "models.pick"          : (v) => v.trim(),
  "models.compactor"     : (v) => v.trim(),
  "limit.default_micros" : settings_limit,
  "fx.brl"               : settings_fx,
  "fcm.service_account"  : (v) => settings_json(v, "O arquivo da conta de serviço"),
  "fcm.google_services"  : (v) => settings_json(v, "O google-services.json"),
  "fcm.package"          : (v) => (PKG.test(v.trim()) ? v.trim() : { error: "Nome de pacote inválido." }),
  "fcm.style"            : (v) => (STYLES.includes(v) ? v : { error: "Estilo de push: use notification ou data." }),
};

let DEFAULTS: Defaults | null = null;
let MEMO: Memo | null = null;

// a DB error is logged once, not per call
let TOLD = false;

// the chats loaded in this process (Billing.start's maps, Elumem.ts)
const LOADED = new Set<Map<string, unknown>>();

// Settings
// ========

export namespace Settings {

  export const SCHEMA = TABLE;

  export const VOICES = [
    "openrouter:openai/gpt-transcribe",
    "openrouter:openai/whisper-large-v3-turbo",
    "openrouter:openai/whisper-large-v3",
    "openrouter:openai/whisper-1",
    "openai:gpt-transcribe",
  ];

  // Elumem.billing calls it; again (tests): the new handle replaces the old
  export function attach(db: Database): void {
    DEFAULTS ??= settings_live();
    db.exec(SCHEMA);
    MEMO = { db, ...Settings.load(db), checked: Date.now() };
    Settings.mirror(MEMO.snap);
  }

  // never throws: a DB error keeps the last snapshot
  export function get(): Snapshot {
    if (MEMO === null) {
      return Settings.loose();
    }
    const now = Date.now();
    if (now - MEMO.checked < FRESH) {
      return MEMO.snap;
    }
    MEMO.checked = now;
    try {
      if (Settings.version(MEMO.db) !== MEMO.version) {
        Object.assign(MEMO, Settings.load(MEMO.db));
        Settings.mirror(MEMO.snap);
      }
    } catch (err: any) {
      if (!TOLD) {
        console.error("settings: " + err.message + ": kept the last read");
        TOLD = true;
      }
    }
    return MEMO.snap;
  }

  // null: saved (a null or "" value deletes its key, which falls back);
  // else why none was
  export function set(changes: Record<string, string | null>, by: string): { error: string } | null {
    if (MEMO === null) {
      return { error: "As configurações não estão disponíveis neste processo." };
    }
    const db = MEMO.db;
    const puts: Array<[string, string | null]> = [];
    for (const [key, raw] of Object.entries(changes ?? {})) {
      const check = CHECKS[key];
      if (check === undefined) {
        return { error: "Configuração desconhecida: " + key + "." };
      }
      const value = settings_text(raw);
      if (value === "") {
        puts.push([key, null]);
        continue;
      }
      const out = check(value);
      if (typeof out !== "string") {
        return out;
      }
      puts.push([key, out === "" ? null : out]);
    }
    try {
      const rows = Settings.rows(db);
      for (const [key, value] of puts) {
        if (value === null) {
          rows.delete(key);
        } else {
          rows.set(key, value);
        }
      }
      const cross = settings_cross(rows);
      if (cross !== null) {
        return cross;
      }
      const now = Date.now();
      db.transaction(() => {
        for (const [key, value] of puts) {
          if (value === null) {
            db.query("delete from settings where key = ?").run(key);
          } else {
            db.query("insert into settings (key, value, at, by) values (?, ?, ?, ?) on conflict (key) do update set value = excluded.value, at = excluded.at, by = excluded.by").run(key, value, now, by ?? "");
          }
        }
      }).immediate();
      Object.assign(MEMO, Settings.load(db), { checked: now });
      Settings.mirror(MEMO.snap);
      return null;
    } catch (err: any) {
      return { error: "Não foi possível salvar as configurações: " + err.message };
    }
  }

  export function admin(): AdminView {
    const s = Settings.get();
    const secret = (name: (typeof SECRETS)[number]): Secret => ({ set: s.keys[name] !== "", source: s.sources[name], hint: s.keys[name] ? Settings.mask(s.keys[name]) : "" });
    const account = settings_parse(s.fcm.service_account);
    const email = typeof account?.client_email === "string" ? account.client_email : null;
    const id = typeof account?.private_key_id === "string" ? account.private_key_id : null;
    return {
      mode      : s.mode,
      keys      : { anthropic: secret("anthropic"), openrouter: secret("openrouter"), openai: secret("openai") },
      pin       : s.pin,
      web       : s.web,
      slugs     : { ...s.slugs },
      voice     : s.voice,
      voice_set : s.voice_set,
      voices    : [...Settings.VOICES],
      models    : { ...s.models, offer: [...s.models.offer], labels: LABELS.filter((l) => Pick.model("claude-api", l) !== undefined) },
      limit     : s.limit,
      fx_brl    : s.fx_brl,
      fcm       : {
        service_account : {
          set          : s.fcm.service_account !== "",
          source       : s.fcm.service_account !== "" ? "painel" : "none",
          hint         : s.fcm.service_account === "" ? "" : email ?? "••••",
          client_email : email,
          key_id       : id === null ? null : Settings.mask(id),
        },
        google_services : s.fcm.google_services,
        package         : s.fcm.package,
        style           : s.fcm.style,
      },
      at        : s.at,
    };
  }

  // "sk-or-…a1b2": a short known prefix and the last 4, the prefix only
  // while 8 or more stay hidden; under 12: "••••"
  export function mask(secret: string): string {
    if (secret.length < 12) {
      return "••••";
    }
    const head = /^(?:[a-z]{2,4}-){1,2}/i.exec(secret)?.[0] ?? "";
    return (secret.length - head.length - 4 >= 8 ? head : "") + "…" + secret.slice(-4);
  }

  // Store
  // -----

  export function version(db: Database): number {
    return Number((db.query("pragma data_version").get() as any)?.data_version ?? 0);
  }

  export function rows(db: Database): Map<string, string> {
    const all = db.query("select key, value from settings").all() as Array<{ key: string; value: string }>;
    return new Map(all.map((r) => [r.key, r.value]));
  }

  // the rows, read at the version they show
  export function load(db: Database): { snap: Snapshot; version: number } {
    const version = Settings.version(db);
    return { snap: Settings.build(Settings.rows(db), DEFAULTS ?? settings_live()), version };
  }

  // the snapshot of these rows over these defaults; a bad row (written by
  // hand) is as if absent
  export function build(rows: Map<string, string>, def: Defaults): Snapshot {
    const row = (key: string, ok: (v: string) => boolean = () => true) => {
      const v = rows.get(key);
      return v !== undefined && v !== "" && ok(v) ? v : undefined;
    };
    const ours = (key: string) => {
      const v = row(key);
      return v === undefined ? undefined : CHECKS[key](v);
    };
    const keys = { anthropic: "", openrouter: "", openai: "" };
    const sources: Snapshot["sources"] = { anthropic: "none", openrouter: "none", openai: "none" };
    for (const name of SECRETS) {
      const mine = ours("key." + name);
      keys[name] = typeof mine === "string" ? mine : def.keys[name];
      sources[name] = typeof mine === "string" ? "painel" : keys[name] ? "env" : "none";
    }
    const models = settings_models(rows, def);
    const voice_set = row("voice.transcriber", (v) => v === "auto" || v === "off" || Settings.VOICES.includes(v)) ?? "auto";
    const limit = Number(row("limit.default_micros", (v) => typeof settings_limit(v) === "string") ?? "-1");
    const fx = row("fx.brl", (v) => typeof settings_fx(v) === "string");
    const slugs = ours("openrouter.slugs");
    return {
      mode      : (row("provider.mode", (v) => MODES.includes(v)) ?? "anthropic") as Mode,
      keys,
      sources,
      pin       : row("openrouter.pin", (v) => v === "0" || v === "1") !== "0",
      web       : (row("openrouter.web", (v) => WEBS.includes(v)) ?? "anthropic") as Web,
      slugs     : typeof slugs === "string" ? JSON.parse(slugs) : {},
      voice     : voice_set === "auto" ? settings_voice(keys) : voice_set,
      voice_set,
      models,
      limit     : limit === -1 ? null : limit,
      fx_brl    : fx === undefined ? null : Number(fx),
      fcm       : {
        service_account : row("fcm.service_account") ?? "",
        google_services : row("fcm.google_services") ?? "",
        package         : row("fcm.package", (v) => PKG.test(v)) ?? PACKAGE,
        style           : (row("fcm.style", (v) => STYLES.includes(v)) ?? "data") as "notification" | "data",
      },
      at        : Date.now(),
    };
  }

  // unattached: from live config, which stays as it is
  export function loose(): Snapshot {
    return Settings.build(new Map(), settings_live());
  }

  // the chats loaded here, kept off config's own pick (mirror)
  export function loaded(chats: Map<string, unknown>): void {
    LOADED.add(chats);
  }

  // into Config's objects, which their readers read per use; a loaded
  // chat holding config.PICK itself (Pick.load gives it when the chat's
  // saved pick is no longer offered: Server.ts Chat.open) gets a copy
  // first, so a new default never moves a chat already open
  export function mirror(s: Snapshot): void {
    for (const name of SECRETS) {
      config.KEYS[name] = s.keys[name];
    }
    config.OFFER.models.splice(0, Infinity, ...s.models.offer);
    const pick = Pick.read(settings_pick(s.models.pick), config.OFFER);
    if (pick !== null) {
      settings_unshare();
      Object.assign(config.PICK, pick);
    }
    const compactor = Pick.read(settings_pick(s.models.compactor), { vendors: ["claude-api"], models: LABELS });
    if (compactor !== null) {
      Object.assign(config.COMPACTOR, compactor);
    }
  }

}

// Helpers
// =======

// each loaded chat's pick (and its memory's, the same object then) that
// is config.PICK itself, made its own copy
function settings_unshare(): void {
  for (const chats of LOADED) {
    for (const chat of chats.values() as Iterable<{ pick?: object; mem?: { pick?: object | null } } | null>) {
      if (chat === null || typeof chat !== "object") {
        continue;
      }
      const own = { ...config.PICK };
      if (chat.pick === config.PICK) {
        chat.pick = own;
      }
      if (chat.mem?.pick === config.PICK) {
        chat.mem.pick = own;
      }
    }
  }
}

function settings_text(raw: unknown): string {
  if (raw === null || raw === undefined) {
    return "";
  }
  if (typeof raw === "boolean") {
    return raw ? "1" : "0";
  }
  return String(raw);
}

function settings_live(): Defaults {
  return {
    keys      : { anthropic: config.KEYS.anthropic ?? "", openrouter: config.KEYS.openrouter ?? "", openai: config.KEYS.openai ?? "" },
    offer     : [...config.OFFER.models],
    pick      : Pick.label(config.PICK),
    compactor : Pick.label(config.COMPACTOR),
  };
}

function settings_secret(v: string): string | { error: string } {
  const key = v.trim();
  if (/\s/.test(key)) {
    return { error: "Chave inválida: não pode ter espaços." };
  }
  if (key.length > 512) {
    return { error: "Chave inválida: longa demais." };
  }
  return key;
}

function settings_slugs(v: string): string | { error: string } {
  const map = settings_parse(v);
  if (map === null || typeof map !== "object" || Array.isArray(map)) {
    return { error: "Slugs: use um objeto JSON, id lógico -> slug." };
  }
  for (const [id, slug] of Object.entries(map)) {
    if (id === "" || typeof slug !== "string" || !SLUG.test(slug)) {
      return { error: "Slug inválido para " + (id || "(vazio)") + ": " + String(slug) + "." };
    }
  }
  return JSON.stringify(map);
}

function settings_offer(v: string): string | { error: string } {
  const labels = [...new Set(v.split(",").map((l) => l.trim()).filter((l) => l !== ""))];
  if (labels.length === 0) {
    return { error: "Ofereça pelo menos um modelo." };
  }
  const bad = labels.find((l) => Pick.model("claude-api", l) === undefined);
  if (bad !== undefined) {
    return { error: "Modelo desconhecido: " + bad + "." };
  }
  return labels.join(",");
}

function settings_limit(v: string): string | { error: string } {
  const n = Number(v.trim());
  if (!/^-?\d+$/.test(v.trim()) || !Number.isSafeInteger(n) || n < -1) {
    return { error: "Limite inválido: use micro-dólares inteiros (-1 = ilimitado)." };
  }
  return String(n);
}

function settings_fx(v: string): string | { error: string } {
  const text = v.trim().replace(",", ".");
  const n = Number(text);
  if (!/^\d+(\.\d+)?$/.test(text) || !(n > 0) || !Number.isFinite(n)) {
    return { error: "Cotação inválida: use um número maior que zero." };
  }
  return String(n);
}

function settings_json(v: string, what: string): string | { error: string } {
  const out = settings_parse(v);
  if (out === null || typeof out !== "object" || Array.isArray(out)) {
    return { error: what + " não é um JSON válido." };
  }
  return v;
}

function settings_parse(text: string): any {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

function settings_pick(label: string): object {
  const [vendor, model, effort, speed] = label.split(":");
  return { vendor, model, effort, speed };
}

// auto: OpenRouter's gpt-transcribe if its key is set, else OpenAI's
function settings_voice(keys: Snapshot["keys"]): string {
  if (keys.openrouter) {
    return "openrouter:openai/gpt-transcribe";
  }
  return keys.openai ? "openai:gpt-transcribe" : "off";
}

// the models: those stored if valid, else the defaults; a default pick
// the offer lacks gives way to its first model
function settings_models(rows: Map<string, string>, def: Defaults): Snapshot["models"] {
  const stored = rows.get("models.offer");
  const offered = stored === undefined ? undefined : settings_offer(stored);
  const offer = typeof offered === "string" ? offered.split(",") : [...def.offer];
  const live = { vendors: config.OFFER.vendors, models: offer };
  const valid = (label: string | undefined, offer: Offer) => label !== undefined && Pick.read(settings_pick(label), offer) !== null;
  const first = offer.find((l) => Pick.model("claude-api", l) !== undefined);
  const fall = valid(def.pick, live) || first === undefined ? def.pick : "claude-api:" + first + ":medium:slow";
  const pick = rows.get("models.pick");
  const compactor = rows.get("models.compactor");
  const all = { vendors: ["claude-api" as const], models: LABELS };
  return {
    offer,
    pick      : valid(pick, live) ? pick! : fall,
    compactor : valid(compactor, all) ? compactor! : def.compactor,
  };
}

// what the rows merged give, checked across keys: null if fine
function settings_cross(rows: Map<string, string>): { error: string } | null {
  const def = DEFAULTS ?? settings_live();
  const stored = rows.get("models.offer");
  const offer = stored === undefined ? def.offer : stored.split(",");
  const live = { vendors: config.OFFER.vendors, models: offer };
  const pick = rows.get("models.pick") ?? def.pick;
  if (Pick.read(settings_pick(pick), live) === null) {
    return { error: "O modelo padrão precisa estar entre os oferecidos." };
  }
  const compactor = rows.get("models.compactor");
  if (compactor !== undefined && Pick.read(settings_pick(compactor), { vendors: ["claude-api"], models: LABELS }) === null) {
    return { error: "O modelo dos resumos não é válido: " + compactor + "." };
  }
  return null;
}
