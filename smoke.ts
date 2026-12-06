// Smoke
// =====
// `bun smoke.ts [recording.m4a]`: a live check of both transports before
// going live, by hand, never by `bun test`. It reads the keys as the
// server does (ANTHROPIC_API_KEY, OPENROUTER_API_KEY, OPENAI_API_KEY) and
// runs each mode whose key is set, with the bodies the wires really send
// (Anthropic.body, Provider.or_body): a cache read on a second call, Opus
// fast, each web search tool, eager_input_streaming, adaptive thinking,
// the full max_tokens on each model, OpenRouter's usage.cost, a pt-BR
// recording on each transcriber, OpenRouter's key credit. It prints a
// table, and what it decides: the `openrouter.web` default, and whether
// OpenRouter takes eager_input_streaming. About US$0.05 a run.

import type { Ask } from "./AskAI.ts";
import type { Item, Tool, Wire } from "./Agent.ts";
import type { Snapshot } from "./Settings.ts";
import { Agent } from "./Agent.ts";
import { Anthropic } from "./Anthropic.ts";
import { Provider, type UsageX } from "./Provider.ts";
import { Settings } from "./Settings.ts";
import * as config from "./Config.ts";

// Types
// =====

type Mode = "anthropic" | "openrouter";

type Row = { mode: Mode | "voz"; check: string; ok: boolean; http: string; detail: string };

// one request's outcome: its status, the API's why, what it streamed
type Got = { status: number; error: string; step: any; use: UsageX | null; ms: number };

// Constants
// =========

const KEYS = { anthropic: config.KEYS.anthropic ?? "", openrouter: config.KEYS.openrouter ?? "", openai: config.KEYS.openai ?? "" };

// a system prompt long enough to be cached (~10k tokens, past any model's least)
const LONG = "Você é um assistente de testes do Elumem. Responda sempre em português do Brasil, em uma linha. ".repeat(400);

const NOTE: Tool = {
  name   : "lembrar",
  info   : "Guarda uma nota curta na memória do usuário.",
  schema : { type: "object", properties: { texto: { type: "string" } }, required: ["texto"] },
};

const MODELS = ["claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5"];

const rows: Row[] = [];

// Smoke
// =====

function smoke_ask(model: string, text: string, more: Partial<Ask> = {}): Ask {
  return { vendor: "claude-api", model, effort: "low", speed: "slow", system: "Responda em uma linha.", blocks: [{ text, mark: true }], searches: 0, server: "", ...more };
}

function smoke_snap(more: Partial<Snapshot> = {}): Snapshot {
  return { ...Settings.get(), keys: KEYS, pin: true, web: "anthropic", slugs: {}, ...more };
}

function smoke_wire(mode: Mode, s: Snapshot): Wire<any> {
  return mode === "anthropic" ? Anthropic.wire : Provider.openrouter(s);
}

// the body a wire sends for this ask; edit: a change past the wire's own
function smoke_body(mode: Mode, ask: Ask, tools: Tool[], max: number, s: Snapshot, edit?: (body: any) => void): any {
  const items: Item[] = [{ $: "User", parts: ask.blocks, imgs: [] }];
  const body: any = smoke_wire(mode, s).body(ask, items, tools, max);
  edit?.(body);
  return body;
}

async function smoke_send(mode: Mode, ask: Ask, body: any, s: Snapshot): Promise<Got> {
  const wire = smoke_wire(mode, s);
  const t0 = performance.now();
  const res = await fetch(wire.url, { method: "POST", headers: wire.headers(KEYS[mode], ask), body: JSON.stringify(body), signal: AbortSignal.timeout(180_000) });
  if (!res.ok || !res.body) {
    return { status: res.status, error: Agent.reason(await res.text()), step: null, use: null, ms: Math.round(performance.now() - t0) };
  }
  const st = wire.start(ask);
  for await (const ev of Agent.events(res.body)) {
    if (wire.read(st, ev, () => {})) {
      break;
    }
  }
  const step = wire.step(st, ask);
  return { status: res.status, error: step.stop === "busy" || step.stop === "fail" ? step.why : "", step, use: wire.usage(st) as UsageX, ms: Math.round(performance.now() - t0) };
}

async function smoke_row(mode: Row["mode"], check: string, run: () => Promise<{ ok: boolean; http: string | number; detail: string }>): Promise<boolean> {
  try {
    const out = await run();
    rows.push({ mode, check, ok: out.ok, http: String(out.http), detail: out.detail.slice(0, 120) });
    return out.ok;
  } catch (err: any) {
    rows.push({ mode, check, ok: false, http: "-", detail: String(err?.message ?? err).slice(0, 120) });
    return false;
  }
}

function smoke_use(got: Got): string {
  const u = got.use;
  if (u === null) {
    return got.error;
  }
  const cost = u.cost === undefined ? "" : " cost=" + u.cost;
  return "in=" + u.input + " write=" + u.write + " read=" + u.read + " out=" + u.output + " web=" + u.searches + " speed=" + u.speed + cost + " " + got.ms + "ms" + (got.error ? " " + got.error : "");
}

// Checks
// ------

async function smoke_mode(mode: Mode): Promise<{ web: Record<string, boolean>; eager: boolean | null }> {
  const s = smoke_snap();
  const web: Record<string, boolean> = {};
  let eager: boolean | null = null;

  await smoke_row(mode, "cache: 2ª chamada lê", async () => {
    const ask = smoke_ask("claude-haiku-5-5", "Diga oi.", { system: LONG });
    const one = await smoke_send(mode, ask, smoke_body(mode, ask, [], 64, s), s);
    const two = await smoke_send(mode, ask, smoke_body(mode, ask, [], 64, s), s);
    return { ok: (two.use?.read ?? 0) > 0, http: one.status + "/" + two.status, detail: "1ª " + smoke_use(one) + " | 2ª " + smoke_use(two) };
  });

  if (mode === "openrouter") {
    await smoke_row(mode, "usage.cost", async () => {
      const ask = smoke_ask("claude-haiku-5-5", "Diga oi.");
      const got = await smoke_send(mode, ask, smoke_body(mode, ask, [], 32, s), s);
      return { ok: typeof got.use?.cost === "number", http: got.status, detail: smoke_use(got) };
    });
    await smoke_row(mode, "sem pin (provider livre)", async () => {
      const free = smoke_snap({ pin: false });
      const ask = smoke_ask("claude-haiku-5-5", "Diga oi.");
      const got = await smoke_send(mode, ask, smoke_body(mode, ask, [], 32, free), free);
      return { ok: got.status === 200 && !got.error, http: got.status, detail: smoke_use(got) };
    });
  }

  await smoke_row(mode, "opus fast", async () => {
    const ask = smoke_ask("claude-opus-5-5", "Diga oi.", { speed: "fast" });
    const got = await smoke_send(mode, ask, smoke_body(mode, ask, [], 64, s), s);
    return { ok: got.use?.speed === "fast", http: got.status, detail: smoke_use(got) };
  });

  // the web tool: upstream's on the direct wire; on OpenRouter each mapping,
  // and upstream's type sent untouched
  const variants: Array<[string, Snapshot, ((b: any) => void) | undefined]> = mode === "anthropic"
    ? [["web_search_20260318", s, undefined]]
    : [
        ["anthropic", smoke_snap({ web: "anthropic" }), undefined],
        ["openrouter", smoke_snap({ web: "openrouter" }), undefined],
        ["web_search_20260318 cru", s, (b) => (b.tools = [{ type: "web_search_20260318", name: "web_search", max_uses: 1 }])],
      ];
  for (const [name, snap, edit] of variants) {
    web[name] = await smoke_row(mode, "busca: " + name, async () => {
      const ask = smoke_ask("claude-sonnet-5-5", "Pesquise na web a manchete principal de hoje no g1 e diga em uma linha.", { searches: 1 });
      const got = await smoke_send(mode, ask, smoke_body(mode, ask, [], 2048, snap, edit), snap);
      const used = (got.use?.searches ?? 0) > 0 || (got.step?.out ?? []).some((b: any) => b.type === "server_tool_use");
      return { ok: got.status === 200 && !got.error && used, http: got.status, detail: smoke_use(got) };
    });
  }

  if (mode === "openrouter") {
    eager = await smoke_row(mode, "eager_input_streaming aceito", async () => {
      const ask = smoke_ask("claude-haiku-5-5", "Use a ferramenta lembrar para guardar: comprar pão.");
      const edit = (b: any) => (b.tools = b.tools.map((t: any) => ({ ...t, eager_input_streaming: true })));
      const got = await smoke_send(mode, ask, smoke_body(mode, ask, [NOTE], 512, s, edit), s);
      return { ok: got.status === 200 && !got.error, http: got.status, detail: "stop=" + (got.step?.stop ?? "-") + " " + smoke_use(got) };
    });
  }

  await smoke_row(mode, "ferramenta (como enviada)", async () => {
    const ask = smoke_ask("claude-haiku-5-5", "Use a ferramenta lembrar para guardar: comprar pão.");
    const got = await smoke_send(mode, ask, smoke_body(mode, ask, [NOTE], 512, s), s);
    return { ok: got.step?.stop === "tools", http: got.status, detail: "stop=" + (got.step?.stop ?? "-") + " " + smoke_use(got) };
  });

  await smoke_row(mode, "thinking adaptive", async () => {
    const ask = smoke_ask("claude-sonnet-5-5", "Quantos números primos há entre 100 e 150? Pense antes.", { effort: "high" });
    const got = await smoke_send(mode, ask, smoke_body(mode, ask, [], 4096, s), s);
    const thought = (got.step?.out ?? []).some((b: any) => b.type === "thinking");
    return { ok: thought, http: got.status, detail: smoke_use(got) };
  });

  for (const model of MODELS) {
    await smoke_row(mode, "max_tokens 128000: " + model, async () => {
      const ask = smoke_ask(model, "Diga oi.");
      const got = await smoke_send(mode, ask, smoke_body(mode, ask, [], 128000, s), s);
      return { ok: got.status === 200 && !got.error, http: got.status, detail: smoke_use(got) };
    });
  }

  if (mode === "openrouter") {
    await smoke_row(mode, "/api/v1/key", async () => {
      const got = await Provider.credit();
      return { ok: !("error" in got), http: "error" in got ? "-" : 200, detail: JSON.stringify(got) };
    });
  }
  return { web, eager };
}

async function smoke_voice(file: string): Promise<void> {
  const audio = Bun.file(file);
  if (!(await audio.exists())) {
    rows.push({ mode: "voz", check: "arquivo", ok: false, http: "-", detail: "não achei " + file });
    return;
  }
  const blob = new Blob([await audio.arrayBuffer()], { type: audio.type.startsWith("audio/") ? audio.type : "audio/mp4" });
  if (KEYS.openrouter) {
    for (const slug of ["openai/gpt-transcribe", "openai/whisper-large-v3-turbo"]) {
      await smoke_row("voz", "openrouter:" + slug, async () => {
        const heard = await Provider.or_hear(blob, slug, KEYS.openrouter);
        return { ok: heard.text.trim() !== "", http: 200, detail: heard.seconds.toFixed(1) + " s, cost=" + heard.cost + ": " + heard.text };
      });
    }
  }
  if (KEYS.openai) {
    await smoke_row("voz", "openai:gpt-transcribe", async () => {
      const heard = await Provider.hear(blob, smoke_snap({ voice: "openai:gpt-transcribe" }));
      return { ok: heard.text.trim() !== "", http: 200, detail: heard.seconds.toFixed(1) + " s: " + heard.text };
    });
  }
}

function smoke_print(): void {
  const cols: Array<keyof Row> = ["mode", "check", "ok", "http", "detail"];
  const cell = (r: Row, c: keyof Row) => (c === "ok" ? (r.ok ? "sim" : "NÃO") : String(r[c]));
  const width = cols.map((c) => Math.max(c.length, ...rows.map((r) => cell(r, c).length)));
  const line = (cells: string[]) => cells.map((v, k) => v.padEnd(width[k])).join("  ");
  console.log(line(cols.map(String)));
  console.log(line(width.map((w) => "-".repeat(w))));
  for (const r of rows) {
    console.log(line(cols.map((c) => cell(r, c))));
  }
}

// Main
// ====

const modes = (["anthropic", "openrouter"] as Mode[]).filter((m) => KEYS[m]);
if (modes.length === 0) {
  console.error("smoke: defina ANTHROPIC_API_KEY e/ou OPENROUTER_API_KEY");
  process.exit(1);
}
let decided: { web: Record<string, boolean>; eager: boolean | null } | null = null;
for (const mode of modes) {
  const out = await smoke_mode(mode);
  if (mode === "openrouter") {
    decided = out;
  }
}
if (process.argv[2]) {
  await smoke_voice(process.argv[2]);
}
smoke_print();
if (decided !== null) {
  const web = ["anthropic", "openrouter"].find((v) => decided!.web[v]) ?? "off";
  console.log("\nopenrouter.web: use \"" + web + "\"" + (web === "anthropic" ? " (o padrão)" : ""));
  console.log("eager_input_streaming no OpenRouter: " + (decided.eager ? "aceito (tirá-lo é só cautela)" : "recusado (Provider.or_body já tira)"));
}
process.exit(rows.every((r) => r.ok) ? 0 : 2);
