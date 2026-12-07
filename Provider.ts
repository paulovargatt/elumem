// Provider
// ========
// How claude-api goes out, as the admin set it (Settings.ts): straight to
// Anthropic (its own wire), or through OpenRouter's Anthropic-compatible
// Messages API. A call takes its transport as it starts (Agent.ask), and
// keeps it through its steps, tool calls and retries; a switch applies to
// the next call. The model stays logical (claude-sonnet-5-5) everywhere
// but OpenRouter's wire body, which takes its slug, drops what OpenRouter
// does not take (eager_input_streaming, the beta and version headers),
// maps the web search tool, and pins the request to Anthropic's own
// upstream (fast, cache and thinking signatures stay on one provider).
// OpenRouter tells a request's cost in its usage, carried as `cost`.
// Voice goes to the transcriber set, whatever the chat's mode; the admin
// tests a mode with one tiny call, and reads OpenRouter's credit.

import type { Wire } from "./Agent.ts";
import type { Usage } from "./Price.ts";
import type { Mode, Snapshot } from "./Settings.ts";
import { Agent } from "./Agent.ts";
import { Anthropic } from "./Anthropic.ts";
import { OpenAI } from "./OpenAI.ts";
import { Settings } from "./Settings.ts";

// Types
// =====

// cost: USD as OpenRouter tells it
export type UsageX = Usage & { via?: "openrouter" | "openai"; cost?: number };

export type Heard = { text: string; seconds: number; model: string; via: "openrouter" | "openai"; cost?: number };

export type Test = { ok: boolean; mode: Mode; ms: number; model: string; reply?: string; error?: string; credit?: Credit };

// USD
export type Credit = { limit: number | null; remaining: number | null; usage: number; usage_daily: number; usage_monthly: number; reset: string | null };

// Constants
// =========

export const SLUGS: Record<string, string> = {
  "claude-opus-5-5"   : "anthropic/claude-opus-5.5",
  "claude-sonnet-5-5" : "anthropic/claude-sonnet-5.5",
  "claude-haiku-5-5"  : "anthropic/claude-haiku-5.5",
};

const OR_MESSAGES = "https://openrouter.ai/api/v1/messages";
const OR_AUDIO    = "https://openrouter.ai/api/v1/audio/transcriptions";
const OR_KEY      = "https://openrouter.ai/api/v1/key";
const MESSAGES    = "https://api.anthropic.com/v1/messages";

// the web search tool OpenRouter's schema lists, by `openrouter.web`
const OR_WEB = { type: "web_search_20260209", name: "web_search" };
const OR_OWN = { type: "openrouter:web_search", engine: "native" };

// what a test call runs on, and asks
const TEST_MODEL = "claude-haiku-5-5";
const TEST_ASK   = [{ role: "user", content: "Responda apenas: ok" }];

// a recording's bytes a second, when the transcriber tells no seconds
// (Server.ts AUDIO)
const AUDIO = 750;

// a recording's file extension, by MIME type; else its subtype
const EXTS: Record<string, string> = {
  "audio/mp4"   : "m4a",
  "audio/m4a"   : "m4a",
  "audio/x-m4a" : "m4a",
  "audio/mpeg"  : "mp3",
  "audio/ogg"   : "ogg",
  "audio/webm"  : "webm",
  "audio/wav"   : "wav",
  "audio/x-wav" : "wav",
  "audio/aac"   : "aac",
  "audio/flac"  : "flac",
};

const OFF     = "A transcrição no servidor está desligada. Use o ditado do teclado do celular.";
const NO_KEY  = "Sem chave configurada.";

// Provider
// ========

export namespace Provider {

  // transcribe, test and credit go out by it (tests replace it); the
  // wires by the global fetch (Agent.send)
  export let fetch: typeof globalThis.fetch = ((...a: Parameters<typeof globalThis.fetch>) => globalThis.fetch(...a)) as typeof globalThis.fetch;

  export function mode(): Mode {
    return Settings.get().mode;
  }

  // the wire of a claude-api call starting now
  export function claude(): Wire<any> {
    const s = Settings.get();
    return s.mode === "anthropic" ? Anthropic.wire : Provider.openrouter(s);
  }

  // OpenRouter's wire, on the snapshot taken as its call started
  export function openrouter(s: Snapshot): Wire<any> {
    return {
      ...Anthropic.wire,
      key     : "openrouter",
      url     : OR_MESSAGES,
      headers : (key) => ({ authorization: "Bearer " + key, "content-type": "application/json" }),
      body    : (ask, items, tools, max) => Provider.or_body(Anthropic.body(ask, items, tools, max), s),
      count   : async () => null,
      read    : (st, ev, on) => {
        const cost = ev?.usage?.cost ?? ev?.message?.usage?.cost;
        if (typeof cost === "number") {
          (st.use as UsageX).cost = cost;
        }
        return Anthropic.read(st, ev, on);
      },
      usage   : (st) => Object.assign(st.use, { via: "openrouter" }) as UsageX,
    };
  }

  // a logical model id as OpenRouter names it: the admin's, ours, or as is
  // (OpenRouter refuses an unknown one, and the call ends down)
  export function slug(model: string, s: Snapshot): string {
    return s.slugs[model] ?? SLUGS[model] ?? model;
  }

  // an Anthropic body made OpenRouter's (mutated, returned)
  export function or_body(body: any, s: Snapshot): any {
    body.model = Provider.slug(body.model, s);
    if (Array.isArray(body.tools)) {
      const tools = body.tools.flatMap((t: any) => {
        if (String(t.type ?? "").startsWith("web_search")) {
          return s.web === "anthropic" ? [{ ...OR_WEB, max_uses: t.max_uses }] : s.web === "openrouter" ? [{ ...OR_OWN, max_uses: t.max_uses }] : [];
        }
        const { eager_input_streaming, ...rest } = t;
        return [rest];
      });
      body.tools = tools.length > 0 ? tools : undefined;
    }
    body.provider = s.pin ? { only: ["anthropic"], allow_fallbacks: false } : undefined;
    return body;
  }

  // Voice
  // -----

  // a recording's words, by the transcriber set
  export async function transcribe(audio: Blob): Promise<Heard> {
    return Provider.hear(audio, Settings.get());
  }

  export async function hear(audio: Blob, s: Snapshot): Promise<Heard> {
    if (s.voice.startsWith("openrouter:")) {
      return Provider.or_hear(audio, s.voice.slice("openrouter:".length), s.keys.openrouter);
    }
    if (s.voice === "openai:gpt-transcribe") {
      if (!s.keys.openai) {
        throw new Error("Falta a chave OpenAI para transcrever áudio.");
      }
      const heard = await OpenAI.transcribe(audio);
      return { ...heard, model: "gpt-transcribe", via: "openai" };
    }
    throw new Error(OFF);
  }

  export async function or_hear(audio: Blob, slug: string, key: string): Promise<Heard> {
    if (!key) {
      throw new Error("Falta a chave OpenRouter para transcrever áudio.");
    }
    const form = new FormData();
    form.append("model", slug);
    form.append("language", "pt");
    form.append("file", audio, "voice." + Provider.ext(audio.type));
    const init = { method: "POST", headers: { authorization: "Bearer " + key }, body: form, signal: AbortSignal.timeout(90_000) };
    const res = await Provider.fetch(OR_AUDIO, init);
    const out = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error("Falha na transcrição: " + (out?.error?.message ?? "HTTP " + res.status));
    }
    // an answer cut short (its body timed out, or not JSON) is a failure,
    // never billed as an empty transcript
    if (typeof out?.text !== "string") {
      throw new Error("Falha na transcrição: resposta incompleta do transcritor.");
    }
    const seconds = out?.usage?.seconds;
    const cost = out?.usage?.cost;
    return {
      text    : out.text,
      seconds : typeof seconds === "number" && Number.isFinite(seconds) ? seconds : audio.size / AUDIO,
      model   : slug,
      via     : "openrouter",
      cost    : typeof cost === "number" ? cost : undefined,
    };
  }

  // a recording's file extension (OpenRouter reads the format from it)
  export function ext(type: string): string {
    const mime = type.split(";")[0].trim().toLowerCase();
    return EXTS[mime] ?? (mime.split("/")[1] || "m4a");
  }

  // Admin
  // -----

  // one tiny call in a mode (default: the current), not billed
  export async function test(mode?: Mode): Promise<Test> {
    const s = Settings.get();
    const m = mode ?? s.mode;
    const open = m === "openrouter";
    const model = open ? Provider.slug(TEST_MODEL, s) : TEST_MODEL;
    const key = s.keys[m];
    if (!key) {
      return { ok: false, mode: m, ms: 0, model, error: NO_KEY };
    }
    const body: any = { model, max_tokens: 16, messages: TEST_ASK };
    if (open && s.pin) {
      body.provider = { only: ["anthropic"], allow_fallbacks: false };
    }
    const headers: Record<string, string> = open
      ? { authorization: "Bearer " + key, "content-type": "application/json" }
      : { "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json" };
    const credit = open ? Provider.credit() : null;
    const t0 = performance.now();
    const out: Test = { ok: false, mode: m, ms: 0, model };
    try {
      const res = await Provider.fetch(open ? OR_MESSAGES : MESSAGES, { method: "POST", headers, body: JSON.stringify(body), signal: AbortSignal.timeout(20_000) });
      const text = await res.text();
      out.ms = Math.round(performance.now() - t0);
      const json = provider_parse(text);
      const blocks = Array.isArray(json?.content) ? json.content.filter((b: any) => b?.type === "text" && typeof b.text === "string") : [];
      out.ok = res.status === 200 && blocks.length > 0;
      if (out.ok) {
        out.reply = blocks.map((b: any) => b.text).join("").trim();
      } else {
        out.error = res.status === 200 ? "A resposta veio sem texto." : "HTTP " + res.status + ": " + Agent.reason(text);
      }
    } catch (err: any) {
      out.ms = Math.round(performance.now() - t0);
      out.error = err?.name === "TimeoutError" ? "Sem resposta em 20 s." : String(err?.message ?? err);
    }
    if (credit !== null) {
      const got = await credit;
      if (!("error" in got)) {
        out.credit = got;
      }
    }
    return out;
  }

  // the OpenRouter key's limit and use (USD)
  export async function credit(): Promise<Credit | { error: string }> {
    const key = Settings.get().keys.openrouter;
    if (!key) {
      return { error: "Falta a chave OpenRouter." };
    }
    try {
      const res = await Provider.fetch(OR_KEY, { headers: { authorization: "Bearer " + key }, signal: AbortSignal.timeout(20_000) });
      const text = await res.text();
      if (!res.ok) {
        return { error: "HTTP " + res.status + ": " + Agent.reason(text) };
      }
      const json = provider_parse(text);
      const d = json?.data ?? json ?? {};
      return {
        limit         : provider_number(d.limit),
        remaining     : provider_number(d.limit_remaining),
        usage         : provider_number(d.usage) ?? 0,
        usage_daily   : provider_number(d.usage_daily) ?? 0,
        usage_monthly : provider_number(d.usage_monthly) ?? 0,
        reset         : typeof d.limit_reset === "string" ? d.limit_reset : null,
      };
    } catch (err: any) {
      return { error: err?.name === "TimeoutError" ? "Sem resposta em 20 s." : String(err?.message ?? err) };
    }
  }

}

// Helpers
// =======

function provider_parse(text: string): any {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

function provider_number(x: unknown): number | null {
  return typeof x === "number" && Number.isFinite(x) ? x : null;
}
