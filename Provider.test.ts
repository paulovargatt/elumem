// Provider test
// =============
// `bun test --isolate Provider.test.ts`. claude-api calls through the real
// Agent loop against a fake vendor that records each request: straight to
// Anthropic as upstream, or through OpenRouter (its URL, Bearer, slug, no
// beta or version header, no eager_input_streaming, the web tool mapped,
// pinned to Anthropic, the rest of the body as is). One stream reads to
// the same step and usage on both wires, OpenRouter's with its cost. A
// reply that starts writing out its prompt stops there, as done. A
// call keeps its transport through a tool step while the admin switches,
// the next call takes the new one and the new key. 402/403 are down at
// once, 429 asks again. Voice goes to the transcriber set; the admin's
// test call and OpenRouter's credit read as told.

import { expect, test } from "bun:test";
import { Database } from "bun:sqlite";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-provider-");

process.env.UNII_DIR = DIR;

// no real key reaches a test, and no request leaves it
for (const name of ["ANTHROPIC_API_KEY", "OPENROUTER_API_KEY", "OPENAI_API_KEY"]) {
  delete process.env[name];
}
const OFFLINE = (async (url: string) => {
  throw new Error("offline test: " + url);
}) as any;
globalThis.fetch = OFFLINE;

const config = await import("./Config.ts");
config.KEYS.anthropic = "ant-env-key";

const { Settings } = await import("./Settings.ts");
const { Provider, SLUGS } = await import("./Provider.ts");
const { Anthropic, STOPS } = await import("./Anthropic.ts");
const { Agent } = await import("./Agent.ts");
const { AskAI } = await import("./AskAI.ts");

Settings.attach(new Database(":memory:"));

const OR_KEY  = "sk-or-v1-first-1111aaaa";
const OR_KEY2 = "sk-or-v1-second-2222bbbb";
const TOOLS   = "http://tools.test/mcp";

const ASK = {
  vendor   : "claude-api" as const,
  model    : "claude-opus-5-5",
  effort   : "high",
  speed    : "fast",
  system   : "You are a test.",
  searches : 2,
  server   : "",
  blocks   : [{ text: "hi", mark: true }],
};

// Fake vendor
// ===========

type Sent = { url: string; headers: Record<string, string>; body: any };

const real = { fetch: OFFLINE, setTimeout, error: console.error };
const sent: Sent[] = [];
const replies: Array<() => Response> = [];
let on_call: () => void = () => {};

function sse(events: unknown[]): Response {
  return new Response(events.map((ev) => "data: " + JSON.stringify(ev) + "\n\n").join(""));
}

// a streamed reply, its usage as both vendors tell it (OpenRouter adds cost)
function answer(text: string): Response {
  return sse([
    { type: "message_start", message: { usage: { input_tokens: 10, cache_creation_input_tokens: 100, cache_read_input_tokens: 50, output_tokens: 1, cost: 0.001 } } },
    { type: "content_block_start", index: 0, content_block: { type: "text", text: "" } },
    { type: "content_block_delta", index: 0, delta: { type: "text_delta", text } },
    { type: "content_block_stop", index: 0 },
    { type: "message_delta", delta: { stop_reason: "end_turn" }, usage: { output_tokens: 20, speed: "fast", server_tool_use: { web_search_requests: 1 }, cost: 0.0042 } },
    { type: "message_stop" },
  ]);
}

function tool_call(): Response {
  return sse([
    { type: "message_start", message: { usage: { input_tokens: 5 } } },
    { type: "content_block_start", index: 0, content_block: { type: "tool_use", id: "t1", name: "echo", input: {} } },
    { type: "content_block_delta", index: 0, delta: { type: "input_json_delta", partial_json: '{"x":1}' } },
    { type: "content_block_stop", index: 0 },
    { type: "message_delta", delta: { stop_reason: "tool_use" }, usage: { output_tokens: 7 } },
    { type: "message_stop" },
  ]);
}

function rpc(msg: any): Response {
  if (msg.method === "tools/list") {
    return Response.json({ jsonrpc: "2.0", id: 1, result: { tools: [{ name: "echo", description: "Echoes.", inputSchema: { type: "object" } }] } });
  }
  on_call();
  return Response.json({ jsonrpc: "2.0", id: 1, result: { content: [{ type: "text", text: "echoed" }] } });
}

async function vendor(url: string, init: any): Promise<Response> {
  if (String(url) === TOOLS) {
    return rpc(JSON.parse(init.body));
  }
  sent.push({ url: String(url), headers: init.headers, body: JSON.parse(init.body) });
  return (replies.shift() ?? (() => answer("ok")))();
}

// runs `go` against the fake vendor, timers 1000 times fast, the log kept
async function faked(go: (logged: string[]) => Promise<void>): Promise<void> {
  const logged: string[] = [];
  sent.length = 0;
  replies.length = 0;
  on_call = () => {};
  globalThis.fetch = vendor as any;
  globalThis.setTimeout = ((go: () => void, ms = 0) => real.setTimeout(go, ms / 1000)) as any;
  console.error = (...args: unknown[]) => logged.push(args.join(" "));
  try {
    await go(logged);
  } finally {
    Object.assign(globalThis, { fetch: real.fetch, setTimeout: real.setTimeout });
    console.error = real.error;
  }
}

function mode(m: "anthropic" | "openrouter", more: Record<string, string | null> = {}): void {
  expect(Settings.set({ "provider.mode": m, ...more }, "test")).toBeNull();
}

// a call's end, and what each of its paid requests used
async function call(ask: object = {}): Promise<{ end: any; used: any[] }> {
  const used: any[] = [];
  const bill = async () => ({ max: 128000, cut: null, end: (u: any) => used.push(u) });
  const end = await Agent.ask({ ...ASK, bill, ...ask } as any, () => {}).done;
  return { end, used };
}

// Wires
// =====

test("anthropic mode: upstream's request", () => faked(async () => {
  mode("anthropic");
  expect(Provider.mode()).toBe("anthropic");
  expect(Provider.claude()).toBe(Anthropic.wire);
  const { end, used } = await call();
  expect(end).toMatchObject({ ok: true, text: "ok" });
  expect(sent).toHaveLength(1);
  const [req] = sent;
  expect(req.url).toBe("https://api.anthropic.com/v1/messages");
  expect(req.headers).toEqual({ "x-api-key": "ant-env-key", "anthropic-version": "2023-06-01", "content-type": "application/json", "anthropic-beta": "fast-mode-2026-02-01" });
  expect(req.body.model).toBe("claude-opus-5-5");
  expect(req.body.tools).toEqual([{ type: "web_search_20260318", name: "web_search", max_uses: 2 }]);
  expect(req.body.provider).toBeUndefined();
  expect(used[0].run.model).toBe("claude-opus-5-5");
  expect(used[0].use.via).toBeUndefined();
}));

test("openrouter mode: URL, Bearer, slug, body mapped, the rest kept", () => faked(async () => {
  mode("openrouter", { "key.openrouter": OR_KEY });
  const { end, used } = await call({ server: TOOLS });
  expect(end).toMatchObject({ ok: true, text: "ok" });
  const [req] = sent;
  expect(req.url).toBe("https://openrouter.ai/api/v1/messages");
  expect(req.headers).toEqual({ authorization: "Bearer " + OR_KEY, "content-type": "application/json" });
  expect(req.body.model).toBe("anthropic/claude-opus-5.5");
  expect(req.body.tools).toEqual([
    { name: "echo", description: "Echoes.", input_schema: { type: "object" } },
    { type: "web_search_20260209", name: "web_search", max_uses: 2 },
  ]);
  expect(req.body.provider).toEqual({ only: ["anthropic"], allow_fallbacks: false });
  expect(req.body.system).toEqual([{ type: "text", text: ASK.system, cache_control: { type: "ephemeral" } }]);
  expect(req.body.cache_control).toEqual({ type: "ephemeral" });
  expect(req.body.thinking).toEqual({ type: "adaptive", display: "summarized" });
  expect(req.body.output_config).toEqual({ effort: "high" });
  expect(req.body.speed).toBe("fast");
  expect(req.body.stream).toBe(true);
  expect(req.body.max_tokens).toBe(128000);
  expect(used[0]).toMatchObject({ run: { vendor: "claude-api", model: "claude-opus-5-5" }, use: { via: "openrouter", cost: 0.0042, input: 10, write: 100, read: 50, output: 20 } });
}));

test("or_body: slugs, the web tool by each setting, the pin", () => {
  const s = Settings.get();
  const body = () => Anthropic.body({ ...ASK, model: "claude-sonnet-5-5" } as any, [], [{ name: "t", info: "T", schema: {} }], 1000) as any;
  expect(Provider.or_body(body(), { ...s, web: "anthropic" }).tools).toEqual([{ name: "t", description: "T", input_schema: {} }, { type: "web_search_20260209", name: "web_search", max_uses: 2 }]);
  expect(Provider.or_body(body(), { ...s, web: "openrouter" }).tools[1]).toEqual({ type: "openrouter:web_search", engine: "native", max_uses: 2 });
  expect(Provider.or_body(body(), { ...s, web: "off" }).tools).toEqual([{ name: "t", description: "T", input_schema: {} }]);
  const bare = Anthropic.body({ ...ASK, searches: 1 } as any, [], [], 1000);
  expect(Provider.or_body(bare, { ...s, web: "off" }).tools).toBeUndefined();
  expect(Provider.or_body(body(), { ...s, pin: false }).provider).toBeUndefined();
  expect(Provider.or_body(body(), s).model).toBe("anthropic/claude-sonnet-5.5");
  expect(Provider.or_body(body(), { ...s, slugs: { "claude-sonnet-5-5": "anthropic/claude-sonnet-5.5:beta" } }).model).toBe("anthropic/claude-sonnet-5.5:beta");
  expect(Provider.slug("claude-x-9", s)).toBe("claude-x-9");
  expect(Object.keys(SLUGS)).toEqual(["claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5"]);
});

test("one stream reads alike on both wires; OpenRouter's adds via and cost", async () => {
  const events = async (res: Response) => {
    const out: any[] = [];
    for await (const ev of Agent.events(res.body!)) {
      out.push(ev);
    }
    return out;
  };
  const read = async (wire: any) => {
    const st = wire.start(ASK);
    const shown: string[] = [];
    let done = false;
    for (const ev of await events(answer("olá"))) {
      done = wire.read(st, ev, (_k: string, text: string) => shown.push(text));
    }
    return { done, shown, step: wire.step(st, ASK), use: { ...wire.usage(st) } };
  };
  const direct = await read(Anthropic.wire);
  const routed = await read(Provider.openrouter(Settings.get()));
  expect(routed.done).toBe(true);
  expect(routed.step).toEqual(direct.step);
  expect(routed.shown).toEqual(direct.shown);
  const { via, cost, ...rest } = routed.use;
  expect(rest).toEqual(direct.use);
  expect(direct.use).toEqual({ input: 10, write: 100, read: 50, output: 20, searches: 1, seconds: 0, speed: "fast" });
  expect({ via, cost }).toEqual({ via: "openrouter", cost: 0.0042 });
});

// a reply cut where it began writing out its prompt
function cut(blocks: any[]): Response {
  const evs: any[] = [{ type: "message_start", message: { usage: { input_tokens: 5 } } }];
  blocks.forEach((b, index) => {
    evs.push({ type: "content_block_start", index, content_block: b.type === "text" ? { type: "text", text: "" } : { ...b, input: {} } });
    evs.push({ type: "content_block_delta", index, delta: b.type === "text" ? { type: "text_delta", text: b.text } : { type: "input_json_delta", partial_json: '{"x":' } });
    evs.push({ type: "content_block_stop", index });
  });
  evs.push({ type: "message_delta", delta: { stop_reason: "stop_sequence", stop_sequence: "<chat>" }, usage: { output_tokens: 3 } }, { type: "message_stop" });
  return sse(evs);
}

test("a reply that starts writing out its prompt is cut there and ends as done, on both wires", () => faked(async () => {
  for (const m of ["anthropic", "openrouter"] as const) {
    mode(m, { "key.openrouter": OR_KEY });
    sent.length = 0;
    replies.push(tool_call, () => cut([{ type: "text", text: "Combinado.\n\n" }]));
    const { end } = await call({ server: TOOLS });
    expect(end).toMatchObject({ ok: true, text: "Combinado." });
    expect(sent).toHaveLength(2);
    expect(sent.map((r) => r.body.stop_sequences)).toEqual([STOPS, STOPS]);
  }
  expect(STOPS).toEqual(["<chat>", "</chat>", "Turn: the user's new message"]);

  // nothing before the cut, or a tool call it was in: no reply, no call
  const step = async (res: Response) => {
    const st = Anthropic.wire.start(ASK as any);
    for await (const ev of Agent.events(res.body!)) {
      Anthropic.wire.read(st, ev, () => {});
    }
    return Anthropic.wire.step(st, ASK as any);
  };
  expect(await step(cut([{ type: "text", text: "" }]))).toMatchObject({ stop: "done", uses: [], entries: [] });
  const torn = await step(cut([{ type: "text", text: "Vou anotar." }, { type: "tool_use", id: "t9", name: "todo" }]));
  expect(torn).toMatchObject({ stop: "done", uses: [], entries: [{ kind: "unii", text: "Vou anotar." }] });
  expect(torn.out.map((b: any) => b.type)).toEqual(["text"]);
  mode("anthropic");
}));

test("a switch applies to the next call; a running one keeps its transport", () => faked(async () => {
  mode("anthropic");
  replies.push(tool_call, () => answer("done"));
  on_call = () => mode("openrouter", { "key.openrouter": OR_KEY });
  const first = await AskAI.ask({ ...ASK, server: TOOLS, blocks: [{ text: "first", mark: false }] }, () => {}).done;
  expect(first).toMatchObject({ ok: true, text: "done" });
  expect(sent.map((r) => r.url)).toEqual(["https://api.anthropic.com/v1/messages", "https://api.anthropic.com/v1/messages"]);
  expect(sent[1].body.messages.at(-1).content[0]).toMatchObject({ type: "tool_result", tool_use_id: "t1" });
  const second = await AskAI.ask({ ...ASK, blocks: [{ text: "second", mark: false }] }, () => {}).done;
  expect(second).toMatchObject({ ok: true });
  expect(sent[2].url).toBe("https://openrouter.ai/api/v1/messages");
  expect(sent[2].headers.authorization).toBe("Bearer " + OR_KEY);

  mode("openrouter", { "key.openrouter": OR_KEY2 });
  expect(config.KEYS.openrouter).toBe(OR_KEY2);
  await call();
  expect(sent[3].headers.authorization).toBe("Bearer " + OR_KEY2);
}));

test("no OpenRouter key: the call says which to set", () => faked(async () => {
  mode("openrouter", { "key.openrouter": null });
  const { end } = await call();
  expect(end.ok).toBe(false);
  expect(end.text).toBe("no API key: set OPENROUTER_API_KEY");
  expect(sent).toHaveLength(0);
  mode("openrouter", { "key.openrouter": OR_KEY });
}));

test("402 and 403 are down at once; 429 asks again", () => faked(async (logged) => {
  for (const status of [402, 403]) {
    sent.length = 0;
    replies.push(() => Response.json({ error: { code: status, message: "Insufficient credits" } }, { status }));
    const { end, used } = await call();
    expect(end).toMatchObject({ ok: false, stop: "down" });
    expect(sent).toHaveLength(1);
    expect(used).toEqual([null]);
  }
  expect(logged.filter((l) => l.includes("Insufficient credits"))).toHaveLength(2);
  sent.length = 0;
  replies.push(() => Response.json({ error: { message: "Rate limited" } }, { status: 429, headers: { "retry-after": "1" } }));
  const { end, used } = await call();
  expect(end).toMatchObject({ ok: true, text: "ok" });
  expect(sent).toHaveLength(2);
  expect(used.map((u) => u?.use.via ?? null)).toEqual([null, "openrouter"]);
}));

// Voice
// =====

Provider.fetch = OFFLINE;

type Heard = { url: string; init: any };

function hear(reply: Response): Heard[] {
  const got: Heard[] = [];
  Provider.fetch = (async (url: string, init: any) => (got.push({ url: String(url), init }), reply)) as any;
  return got;
}

test("transcribe by the setting: OpenRouter's multipart, seconds told or guessed", async () => {
  expect(Settings.set({ "voice.transcriber": "auto", "key.openrouter": OR_KEY }, "test")).toBeNull();
  const audio = new Blob([new Uint8Array(1500)], { type: "audio/mp4" });
  let got = hear(Response.json({ text: "olá mundo", usage: { cost: 0.0001 } }));
  expect(await Provider.transcribe(audio)).toEqual({ text: "olá mundo", seconds: 2, model: "openai/gpt-transcribe", via: "openrouter", cost: 0.0001 });
  expect(got[0].url).toBe("https://openrouter.ai/api/v1/audio/transcriptions");
  expect(got[0].init.headers).toEqual({ authorization: "Bearer " + OR_KEY });
  const form = got[0].init.body as FormData;
  expect(form.get("model")).toBe("openai/gpt-transcribe");
  expect(form.get("language")).toBe("pt");
  expect((form.get("file") as File).name).toBe("voice.m4a");
  expect(got[0].init.signal).toBeInstanceOf(AbortSignal);

  expect(Settings.set({ "voice.transcriber": "openrouter:openai/whisper-large-v3-turbo" }, "test")).toBeNull();
  got = hear(Response.json({ text: "oi", usage: { seconds: 4.5 } }));
  expect(await Provider.transcribe(new Blob(["x"], { type: "audio/ogg;codecs=opus" }))).toEqual({ text: "oi", seconds: 4.5, model: "openai/whisper-large-v3-turbo", via: "openrouter", cost: undefined });
  expect((got[0].init.body.get("file") as File).name).toBe("voice.ogg");

  hear(Response.json({ error: { message: "bad audio" } }, { status: 400 }));
  await expect(Provider.transcribe(audio)).rejects.toThrow("Falha na transcrição: bad audio");
  expect(Provider.ext("audio/x-wav")).toBe("wav");
  expect(Provider.ext("audio/3gpp")).toBe("3gpp");
  expect(Provider.ext("")).toBe("m4a");
});

test("transcribe: off, a missing key, OpenAI's own path", async () => {
  const audio = new Blob([new Uint8Array(750)], { type: "audio/mp4" });
  const got = hear(Response.json({}));
  expect(Settings.set({ "voice.transcriber": "off" }, "test")).toBeNull();
  await expect(Provider.transcribe(audio)).rejects.toThrow("A transcrição no servidor está desligada. Use o ditado do teclado do celular.");
  expect(Settings.set({ "voice.transcriber": "openrouter:openai/whisper-1", "key.openrouter": null }, "test")).toBeNull();
  await expect(Provider.transcribe(audio)).rejects.toThrow("Falta a chave OpenRouter para transcrever áudio.");
  expect(Settings.set({ "voice.transcriber": "openai:gpt-transcribe" }, "test")).toBeNull();
  await expect(Provider.transcribe(audio)).rejects.toThrow("Falta a chave OpenAI para transcrever áudio.");
  expect(got).toHaveLength(0);

  expect(Settings.set({ "key.openai": "sk-openai-test-3333" }, "test")).toBeNull();
  const asked: string[] = [];
  globalThis.fetch = (async (url: string, init: any) => (asked.push(String(url) + " " + init.headers.authorization), Response.json({ text: "oi", usage: { seconds: 3 } }))) as any;
  try {
    expect(await Provider.transcribe(audio)).toEqual({ text: "oi", seconds: 3, model: "gpt-transcribe", via: "openai" });
  } finally {
    globalThis.fetch = real.fetch;
  }
  expect(asked).toEqual(["https://api.openai.com/v1/audio/transcriptions Bearer sk-openai-test-3333"]);
  expect(Settings.set({ "key.openai": null, "voice.transcriber": null, "key.openrouter": OR_KEY }, "test")).toBeNull();
});

// Admin
// =====

test("test(): one tiny call per mode, read as told", async () => {
  const got: Heard[] = [];
  const replies: Record<string, () => Response> = {
    "https://api.anthropic.com/v1/messages" : () => Response.json({ content: [{ type: "text", text: "ok" }] }),
    "https://openrouter.ai/api/v1/messages" : () => Response.json({ content: [{ type: "text", text: "ok." }] }),
    "https://openrouter.ai/api/v1/key"      : () => Response.json({ data: { limit: 10, limit_remaining: 7.5, usage: 2.5, usage_daily: 0.1, usage_monthly: 2.5, limit_reset: "monthly" } }),
  };
  Provider.fetch = (async (url: string, init: any) => (got.push({ url: String(url), init }), replies[String(url)]())) as any;

  const direct = await Provider.test("anthropic");
  expect(direct).toMatchObject({ ok: true, mode: "anthropic", model: "claude-haiku-5-5", reply: "ok" });
  expect(direct.ms).toBeGreaterThanOrEqual(0);
  expect(got[0].init.headers).toEqual({ "x-api-key": "ant-env-key", "anthropic-version": "2023-06-01", "content-type": "application/json" });
  expect(JSON.parse(got[0].init.body)).toEqual({ model: "claude-haiku-5-5", max_tokens: 16, messages: [{ role: "user", content: "Responda apenas: ok" }] });

  got.length = 0;
  mode("openrouter", { "key.openrouter": OR_KEY });
  const routed = await Provider.test();
  expect(routed).toMatchObject({ ok: true, mode: "openrouter", model: "anthropic/claude-haiku-5.5", reply: "ok." });
  expect(routed.credit).toEqual({ limit: 10, remaining: 7.5, usage: 2.5, usage_daily: 0.1, usage_monthly: 2.5, reset: "monthly" });
  const req = got.find((r) => r.url.endsWith("/messages"))!;
  expect(req.init.headers).toEqual({ authorization: "Bearer " + OR_KEY, "content-type": "application/json" });
  expect(JSON.parse(req.init.body).provider).toEqual({ only: ["anthropic"], allow_fallbacks: false });

  replies["https://api.anthropic.com/v1/messages"] = () => Response.json({ type: "error", error: { type: "authentication_error", message: "invalid x-api-key" } }, { status: 401 });
  expect(await Provider.test("anthropic")).toMatchObject({ ok: false, error: "HTTP 401: invalid x-api-key" });
  replies["https://api.anthropic.com/v1/messages"] = () => Response.json({ content: [] });
  expect(await Provider.test("anthropic")).toMatchObject({ ok: false, error: "A resposta veio sem texto." });

  got.length = 0;
  expect(Settings.set({ "key.openrouter": null }, "test")).toBeNull();
  expect(await Provider.test("openrouter")).toEqual({ ok: false, mode: "openrouter", ms: 0, model: "anthropic/claude-haiku-5.5", error: "Sem chave configurada." });
  expect(await Provider.credit()).toEqual({ error: "Falta a chave OpenRouter." });
  expect(got).toHaveLength(0);
});

test("credit(): OpenRouter's key, read or refused", async () => {
  expect(Settings.set({ "key.openrouter": OR_KEY }, "test")).toBeNull();
  const got = hear(Response.json({ data: { limit: null, limit_remaining: null, usage: 1.25, usage_daily: 0, usage_monthly: 1.25, limit_reset: null } }));
  expect(await Provider.credit()).toEqual({ limit: null, remaining: null, usage: 1.25, usage_daily: 0, usage_monthly: 1.25, reset: null });
  expect(got[0].url).toBe("https://openrouter.ai/api/v1/key");
  expect(got[0].init.headers).toEqual({ authorization: "Bearer " + OR_KEY });
  hear(Response.json({ error: { code: 401, message: "User not found." } }, { status: 401 }));
  expect(await Provider.credit()).toEqual({ error: "HTTP 401: User not found." });
});
