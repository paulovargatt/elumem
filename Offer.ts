// Offer
// =====
// What Elumem offers to do for a user who didn't ask: a reminder, an
// event in their calendar or an alarm, for a thing they said they need
// ("preciso comprar ração") and gave no time for. The agent's tool
// `offer` (Skills.ts) makes one with one or two times it thinks fit; the
// user's app shows it as a card with a button for each time and one to
// say no (GET /api/offers). A tap does it with no call to the model
// (POST /api/offers/take: a reminder, Remind.ts; an event or an alarm,
// asked of the phone, Hands.ts) or closes it (POST /api/offers/refuse).
//
// One made in the chat is before the user at once. One made by the
// night's reflection (Night.ts) is shown in the morning (SHOW, the
// user's hour), when the clock here pushes it to their phones, where the
// notification carries the same buttons.
//
// An offer the user saw and then wrote past, without a tap, is closed
// (lapsed): their words are for Elumem to act on, and a card left there
// could be tapped for what was already done by hand. One never answered
// ends at its `until` (expired). Elumem is told each outcome once, at
// the start of a turn's message (Server.ts Chat.context, Chat.call), with
// what still waits and what was turned down lately; what was turned down
// can't be offered again, and the night's offers stop while the user
// answers none.

import type { Database } from "bun:sqlite";
import type { User } from "./Cloud.ts";
import { Clock } from "./Clock.ts";
import { Hands } from "./Hands.ts";
import { Push } from "./Push.ts";
import { Remind } from "./Remind.ts";

// Types
// =====

export type Kind  = "remind" | "event" | "alarm";
export type Src   = "chat" | "night";
export type State = "open" | "taken" | "refused" | "lapsed" | "expired";

// a time offered: `when` as the model gave it (the user's clock), `at`
// when that is (an all-day event: its day's UTC midnight; an alarm: when
// it next rings), `until` till when a tap on it still makes sense
export type Option = { when: string; at: number; all_day: boolean; until: number };

// an offer: what the tap makes (`text`: the reminder's words, the event's
// title, the alarm's label), when the user sees it (`show`) and whether
// their phones were told (`pushed`), how it ended (`pick`: the time
// tapped; `made`: what that made) and when Elumem was told so
export type Offer = {
  id: number; user: string; kind: Kind; text: string; options: Option[]; where: string; days: number[]; tz: string; src: Src;
  show: number; pushed: number | null; until: number; state: State; pick: number | null; made: string; at: number | null; told: number | null; created: number;
};

// as the model asks for one
export type Asked = { kind?: unknown; text?: unknown; when?: unknown; where?: unknown; days?: unknown };

// Constants
// =========

const DAY  = 864e5;
const HOUR = 36e5;

export const KINDS: Kind[] = ["remind", "event", "alarm"];

const DAYS = ["sun", "mon", "tue", "wed", "thu", "fri", "sat"];
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const TIME = /^([01]\d|2[0-3]):([0-5]\d)$/;

// the most times in one, a text's and a place's most characters, and how
// far ahead a time may be
const LIMITS = { options: 2, text: 120, where: 120, far: 5 * 366 * DAY };

// how long one stays before the user, and the hour of their morning the
// night's are shown at
const OPEN = 2 * DAY;
const SHOW = 9;

// from the chat: the most waiting at once and made in a day. The
// night's: the most in a night and in a week, and how many left
// unanswered end them. How long a refusal holds
const CHAT    = { open: 2, day: 6 };
const NIGHT   = { night: 2, week: 5, ignored: 2 };
const REFUSAL = 30 * DAY;

// how long ended ones are kept, and how many refusals a turn is told of
const KEEP = 90 * DAY;
const TOLD = 5;

// how often the clock looks for those to show
const TICK = 60_000;

const NAMES: Record<Kind, string> = { remind: "reminder", event: "event", alarm: "alarm" };

// a push's title on the phone
const TITLES: Record<Kind, string> = { remind: "Sugestão de lembrete", event: "Sugestão de compromisso", alarm: "Sugestão de alarme" };

const HEAD    = "What you offered the user to do, each shown to them with a button per time and one to say no (a tap does it, with nothing more from you):";
const REFUSED = "Turned down lately, not to be offered again: ";

const KIND    = "`kind` is one of " + KINDS.join(", ") + ".";
const TEXT    = "An offer needs its `text`: the reminder's words, the event's title or the alarm's label, as the user will read it.";
const COUNT   = "`when` is a list of one or two times, the best first.";
const WALL    = "Each `when` is the user's local time as YYYY-MM-DDTHH:MM";
const CLOCK   = "For an alarm each `when` is the hour it rings, as HH:MM on the user's own clock.";
const FAR     = "That is too far from now.";
const WEEKDAY = "`days` is a list of weekdays: " + DAYS.join(", ") + ".";
const NO_APP  = "Their app can't show an offer's buttons (an older version, or they use the web): ask them in words instead, and do it yourself when they agree.";
const NO_USER = "This account takes no offers.";
const DENIED  = "They turned this down not long ago: don't offer it again.";
const WAITING = "You already offered this, and it waits for their tap: #";
const FULL    = "Two offers of yours already wait for their tap: no more until they answer one.";
const ENOUGH  = "That is enough offers for a day: keep this one in your notes for another time.";
const NIGHTLY = "You already left " + NIGHT.night + " offers tonight, the most.";
const WEEKLY  = "You already left " + NIGHT.week + " offers this week, the most.";
const QUIET   = "They left your last offers unanswered: no more of them until they take or refuse one. Let them be.";

// what the app is told, in the user's language
const GONE   = "Essa sugestão não vale mais.";
const PASSED = "Esse horário já passou.";
const FAILED = "Não deu para fazer agora. Peça de novo na conversa.";

const ROW = "select * from offers where id = ? and user = ?";

const DUE = `select o.* from offers o left join members m on m.user = o.user
  where o.state = 'open' and o.pushed is null and o.show <= ? and o.until > ? and coalesce(m.blocked, 0) = 0 order by o.show limit 100`;

// Offer
// =====

export namespace Offer {

  export const SCHEMA = `
create table if not exists offers (
  id      integer primary key autoincrement,
  user    integer not null,
  kind    text    not null,
  text    text    not null,
  opts    text    not null,
  place   text    not null default '',
  days    text    not null default '[]',
  tz      text    not null,
  src     text    not null default 'chat',
  show    integer not null,
  pushed  integer,
  until   integer not null,
  state   text    not null default 'open',
  pick    integer,
  made    text    not null default '',
  at      integer,
  told    integer,
  created integer not null
);
create index if not exists offers_user on offers (user, state);
create index if not exists offers_show on offers (show) where state = 'open' and pushed is null;
create table if not exists offer_apps (user integer primary key, at integer not null);
create trigger if not exists offers_go after delete on users begin
  delete from offers     where user = old.id;
  delete from offer_apps where user = old.id;
end;
`;

  // Making
  // ------

  // an offer made; a string: why not, for the model. One from the night
  // is shown in the user's morning, so its times come after that
  export function add(cloud: { db: Database }, user: string, x: Asked, src: Src = "chat", now = Date.now()): Offer | string {
    if (!/^\d+$/.test(String(user))) {
      return NO_USER;
    }
    const kind = String(x.kind ?? "") as Kind;
    if (!KINDS.includes(kind)) {
      return KIND;
    }
    const text = offer_text(x.text, LIMITS.text);
    if (text === "") {
      return TEXT;
    }
    const tz = Remind.zone(cloud, user);
    const show = src === "night" ? offer_morning(now, tz) : now;
    const whens = (Array.isArray(x.when) ? x.when : x.when === undefined || x.when === null ? [] : [x.when]).map((w) => String(w).trim());
    if (whens.length === 0 || whens.length > LIMITS.options || new Set(whens).size !== whens.length) {
      return COUNT;
    }
    const days = kind === "alarm" ? offer_days(x.days) : [];
    if (days === null) {
      return WEEKDAY;
    }
    const options: Option[] = [];
    for (const when of whens) {
      const o = offer_option(kind, when, tz, show, days.length > 0);
      if (typeof o === "string") {
        return o;
      }
      options.push(o);
    }
    const where = kind === "event" ? offer_text(x.where, LIMITS.where) : "";
    const until = Math.min(show + OPEN, Math.max(...options.map((o) => o.until)));
    const db = cloud.db;
    const id = db.transaction(() => {
      offer_tidy(db, user, now);
      if (!Offer.app(cloud, user)) {
        return NO_APP;
      }
      // the same words, whatever their case, accents and punctuation
      const near = db.query("select id, state, text from offers where user = ? and (state = 'open' or (state = 'refused' and at > ?)) order by id desc").all(Number(user), now - REFUSAL) as { id: number; state: State; text: string }[];
      const same = near.filter((o) => offer_words(o.text) === offer_words(text));
      if (same.some((o) => o.state === "refused")) {
        return DENIED;
      }
      if (same.length > 0) {
        return WAITING + same[0].id + ".";
      }
      const count = (sql: string, ...args: (string | number)[]) => (db.query("select count(*) n from offers where user = ? and " + sql).get(Number(user), ...args) as { n: number }).n;
      if (src === "chat") {
        if (count("state = 'open' and src = 'chat'") >= CHAT.open) {
          return FULL;
        }
        if (count("src = 'chat' and created > ?", now - DAY) >= CHAT.day) {
          return ENOUGH;
        }
      } else {
        if (count("src = 'night' and created > ?", now - 20 * HOUR) >= NIGHT.night) {
          return NIGHTLY;
        }
        if (count("src = 'night' and created > ?", now - 7 * DAY) >= NIGHT.week) {
          return WEEKLY;
        }
        // those of the night's that ended with no answer since they last answered one
        const { last } = db.query("select coalesce(max(at), 0) last from offers where user = ? and state in ('taken', 'refused')").get(Number(user)) as { last: number };
        if (count("src = 'night' and state = 'expired' and created > ?", last) >= NIGHT.ignored) {
          return QUIET;
        }
      }
      const sql = "insert into offers (user, kind, text, opts, place, days, tz, src, show, pushed, until, created) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id";
      return (db.query(sql).get(Number(user), kind, text, JSON.stringify(options), where, JSON.stringify(days), tz, src, show, src === "chat" ? now : null, until, now) as { id: number }).id;
    }).immediate();
    if (typeof id === "string") {
      return id;
    }
    return Offer.get(cloud, user, id)!;
  }

  // one of the user's; null: none
  export function get(cloud: { db: Database }, user: string, id: number): Offer | null {
    if (!/^\d+$/.test(String(user)) || !Number.isInteger(id)) {
      return null;
    }
    const row = cloud.db.query(ROW).get(id, Number(user)) as any;
    return row === null ? null : offer_row(row);
  }

  // The user
  // --------

  // those before the user now, the oldest first
  export function list(cloud: { db: Database }, user: string, now = Date.now()): Offer[] {
    if (!/^\d+$/.test(String(user))) {
      return [];
    }
    offer_tidy(cloud.db, user, now);
    return (cloud.db.query("select * from offers where user = ? and state = 'open' and show <= ? order by id").all(Number(user), now) as any[]).map(offer_row);
  }

  // a tap on one of its times: what it offered is made. A string: why
  // not, for the user to read
  export function take(cloud: { db: Database }, user: string, id: unknown, pick: unknown, now = Date.now()): Offer | string {
    const db = cloud.db;
    const o = Offer.get(cloud, user, Number(id));
    const n = Number(pick ?? 0);
    if (o === null || o.state !== "open" || o.show > now || o.until <= now) {
      return GONE;
    }
    const option = o.options[n];
    if (!Number.isInteger(n) || option === undefined || option.until <= now) {
      return PASSED;
    }
    // taken first, so two taps make one thing
    if (db.query("update offers set state = 'taken', pick = ?, at = ? where id = ? and state = 'open'").run(n, now, o.id).changes !== 1) {
      return GONE;
    }
    let made: string;
    if (o.kind === "remind") {
      const r = Remind.add(cloud, user, { when: option.when, text: o.text, mode: "say" }, now);
      made = typeof r === "string" ? "" : "reminder #" + r.id;
    } else {
      const dir = Hands.dir(user);
      const a = o.kind === "event" ? Hands.event(dir, { title: o.text, start: option.when, where: o.where }, o.tz, now) : Hands.alarm(dir, { time: option.when, label: o.text, days: o.days.map((d) => DAYS[d]) }, o.tz, now);
      made = typeof a === "string" ? "" : "phone ask #" + a.id;
    }
    if (made === "") {
      db.query("update offers set state = 'open', pick = null, at = null where id = ?").run(o.id);
      return FAILED;
    }
    db.query("update offers set made = ? where id = ?").run(made, o.id);
    if (o.kind !== "remind") {
      Push.fcm(cloud, user, "", "hands");
    }
    return Offer.get(cloud, user, o.id)!;
  }

  // the user says no. False: no such offer waiting
  export function refuse(cloud: { db: Database }, user: string, id: unknown, now = Date.now()): boolean {
    if (!/^\d+$/.test(String(user)) || !Number.isInteger(Number(id))) {
      return false;
    }
    return cloud.db.query("update offers set state = 'refused', at = ? where id = ? and user = ? and state = 'open'").run(now, Number(id), Number(user)).changes === 1;
  }

  // the user wrote at `last` (ms): what they had before them by then
  // and didn't tap is closed, their words being the answer
  export function wrote(cloud: { db: Database }, user: string, last: number): void {
    if (/^\d+$/.test(String(user)) && last > 0) {
      cloud.db.query("update offers set state = 'lapsed', at = ? where user = ? and state = 'open' and show < ?").run(last, Number(user), last);
    }
  }

  // whether the user's app has asked for their offers: one that never
  // did can't show them
  export function app(cloud: { db: Database }, user: string): boolean {
    return /^\d+$/.test(String(user)) && cloud.db.query("select 1 from offer_apps where user = ?").get(Number(user)) !== null;
  }

  // the user's app asked for their offers
  export function seen(cloud: { db: Database }, user: string, now = Date.now()): void {
    if (/^\d+$/.test(String(user))) {
      cloud.db.query("insert into offer_apps (user, at) values (?, ?) on conflict (user) do update set at = excluded.at").run(Number(user), now);
    }
  }

  // Elumem
  // ------

  // what a turn's message tells of the offers, in the user's zone: those
  // waiting, each outcome Elumem doesn't have yet, and what was turned
  // down lately ("": nothing)
  export function show(cloud: { db: Database }, user: string, now: number, tz: string): string {
    if (!/^\d+$/.test(String(user))) {
      return "";
    }
    const db = cloud.db;
    offer_tidy(db, user, now);
    const rows = (db.query("select * from offers where user = ? and (state = 'open' or told is null) order by id").all(Number(user)) as any[]).map(offer_row);
    const lines = rows.map((o) => "- #" + o.id + " " + Offer.say(o, tz) + ": " + offer_outcome(o, now, tz));
    const no = (db.query("select text from offers where user = ? and state = 'refused' and at > ? order by at desc limit ?").all(Number(user), now - REFUSAL, TOLD) as { text: string }[]).map((r) => JSON.stringify(r.text));
    const said = lines.length === 0 ? "" : HEAD + "\n" + lines.join("\n");
    const denied = no.length === 0 ? "" : REFUSED + no.join("; ") + ".";
    return [said, denied].filter((t) => t !== "").join("\n\n");
  }

  // Elumem has read how its offers ended (Offer.show, in a turn's
  // message): none of those is told again
  export function heard(cloud: { db: Database }, user: string, now = Date.now()): void {
    if (/^\d+$/.test(String(user))) {
      cloud.db.query("update offers set told = ? where user = ? and state <> 'open' and told is null").run(now, Number(user));
    }
  }

  // an offer for a model to read: `reminder "Comprar ração" at Saturday,
  // 2026-12-12 09:00 or Sunday, 2026-12-13 10:00`
  export function say(o: Offer, tz: string): string {
    const where = o.where === "" ? "" : " (" + o.where + ")";
    const every = o.days.length === 0 ? "" : ", every " + o.days.map((d) => DAYS[d]).join(", ");
    return NAMES[o.kind] + " " + JSON.stringify(o.text) + where + " at " + o.options.map((option) => offer_time(o.kind, option)).join(" or ") + every;
  }

  // what the tool says of one just made
  export function made(o: Offer): string {
    const said = "Offered (#" + o.id + "): " + Offer.say(o, o.tz) + ". ";
    if (o.src === "night") {
      return said + "They see it at " + Clock.now(o.show, o.tz) + ", on their phone, with a button for each time and one to say no.";
    }
    return said + "They see it now under your reply, with a button for each time and one to say no: a tap does it, and you are told at the start of a later message. If your reply does not say yet what you offer, say it in a line; if it does, write nothing more. Don't schedule it yourself unless they answer in words.";
  }

  // The clock
  // ---------

  // every `tick`, each of `mine` whose time to be shown came is pushed
  // to its user's phones, once; answers what stops it
  export function start(cloud: { db: Database }, mine: (user: string) => boolean, tick = TICK, push: (o: Offer) => unknown = (o) => Offer.push(cloud, o)): () => void {
    let busy = false;
    const run = async () => {
      if (busy) {
        return;
      }
      busy = true;
      try {
        const now = Date.now();
        for (const o of (cloud.db.query(DUE).all(now, now) as any[]).map(offer_row).filter((o) => mine(o.user))) {
          if (cloud.db.query("update offers set pushed = ? where id = ? and pushed is null").run(now, o.id).changes === 1) {
            await push(o);
          }
        }
      } catch (err: any) {
        console.error("offer: " + (err?.stack ?? err));
      } finally {
        busy = false;
      }
    };
    const timer = setInterval(run, tick);
    return () => clearInterval(timer);
  }

  // an offer to its user's phones: the app builds the notification, with
  // its buttons, from what this carries
  export function push(cloud: { db: Database }, o: Offer): void {
    Push.fcm(cloud, o.user, o.text, "offer", { oid: String(o.id), kind: o.kind, opts: JSON.stringify(offer_buttons(o, Date.now())), where: o.where, days: o.days.join(","), until: String(o.until) }, TITLES[o.kind]);
  }

  // The app
  // -------

  // GET /api/offers: those before the user, each with its times still
  // worth a tap. POST /api/offers/take {id, pick}: a tap on time `pick`.
  // POST /api/offers/refuse {id}: no. null: not this file's, or nobody
  // signed in
  export async function http(cloud: { db: Database }, req: Request, user: User | null): Promise<Response | null> {
    const path = new URL(req.url).pathname;
    if (user === null || (path !== "/api/offers" && path !== "/api/offers/take" && path !== "/api/offers/refuse")) {
      return null;
    }
    if (path === "/api/offers") {
      if (req.method !== "GET") {
        return null;
      }
      const now = Date.now();
      Offer.seen(cloud, user.id, now);
      const offers = Offer.list(cloud, user.id, now).map((o) => ({ id: o.id, kind: o.kind, text: o.text, where: o.where, days: o.days, until: o.until, options: offer_buttons(o, now) })).filter((o) => o.options.length > 0);
      return Response.json({ offers }, { headers: { "cache-control": "no-store" } });
    }
    if (req.method !== "POST" || !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => null) as any;
    if (body === null || typeof body !== "object") {
      return Response.json({ error: GONE }, { status: 400 });
    }
    if (path === "/api/offers/refuse") {
      return Offer.refuse(cloud, user.id, body.id) ? Response.json({ ok: true }) : Response.json({ error: GONE }, { status: 409 });
    }
    const made = Offer.take(cloud, user.id, body.id, body.pick);
    return typeof made === "string" ? Response.json({ error: made }, { status: 409 }) : Response.json({ ok: true, kind: made.kind });
  }

}

// Functions
// =========

// a text as kept: one line, its most characters
function offer_text(text: unknown, most: number): string {
  if (typeof text !== "string") {
    return "";
  }
  return Array.from(text.toWellFormed().replace(/\s+/g, " ").trim()).slice(0, most).join("");
}

// a text's words alone, to tell the same offer made again
function offer_words(text: string): string {
  return text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}

// the weekdays an alarm repeats on (none: once); null: not weekdays
function offer_days(days: unknown): number[] | null {
  if (days === undefined || days === null) {
    return [];
  }
  if (!Array.isArray(days)) {
    return null;
  }
  const got: number[] = [];
  for (const d of days) {
    const n = DAYS.indexOf(String(d).trim().toLowerCase().slice(0, 3));
    if (n < 0) {
      return null;
    }
    if (!got.includes(n)) {
      got.push(n);
    }
  }
  return got.sort((a, b) => a - b);
}

// the next time the user's morning hour comes, at or after `now`: when a
// night's offer is put before them
function offer_morning(now: number, tz: string): number {
  const today = Clock.wall(now, tz);
  const at = Clock.utc({ ...today, h: SHOW, min: 0 }, tz);
  if (at >= now) {
    return at;
  }
  const next = Clock.wall(Clock.flat({ ...today, h: 12, min: 0 }) + DAY, "UTC");
  return Clock.utc({ ...next, h: SHOW, min: 0 }, tz);
}

// one time of an offer, as the user's clock in `tz` shows it, worth a
// tap from `from` on (when they see it); a string: why not, for the model
function offer_option(kind: Kind, when: string, tz: string, from: number, repeats: boolean): Option | string {
  const late = "That time has passed, or comes before they see the offer (" + Clock.now(from, tz) + "): pick a later one.";
  if (kind === "alarm") {
    const m = TIME.exec(when);
    if (m === null) {
      return CLOCK;
    }
    const today = Clock.wall(from, tz);
    let rings = Clock.utc({ ...today, h: Number(m[1]), min: Number(m[2]) }, tz);
    if (rings <= from) {
      const next = Clock.wall(Clock.flat({ ...today, h: 12, min: 0 }) + DAY, "UTC");
      rings = Clock.utc({ ...next, h: Number(m[1]), min: Number(m[2]) }, tz);
    }
    return { when, at: rings, all_day: false, until: repeats ? from + OPEN : rings };
  }
  if (kind === "event" && DATE.test(when)) {
    const day = Clock.parse(when + "T00:00");
    if (day === null) {
      return WALL + ", or YYYY-MM-DD for an all-day event.";
    }
    const at = Clock.flat(day);
    if (Clock.utc(day, tz) + DAY <= from) {
      return late;
    }
    return Math.abs(at - from) > LIMITS.far ? FAR : { when, at, all_day: true, until: Clock.utc(day, tz) + DAY };
  }
  const w = Clock.parse(when);
  if (w === null) {
    return WALL + (kind === "event" ? ", or YYYY-MM-DD for an all-day event." : ", like " + Clock.text(Clock.wall(from + DAY, tz)) + ".");
  }
  const at = Clock.utc(w, tz);
  if (at <= from) {
    return late;
  }
  return at - from > LIMITS.far ? FAR : { when: Clock.text(w), at, all_day: false, until: at };
}

// a time of an offer for a model to read
function offer_time(kind: Kind, o: Option): string {
  if (kind === "alarm") {
    return o.when;
  }
  const w = Clock.parse(o.all_day ? o.when + "T00:00" : o.when)!;
  return o.all_day ? Clock.show(w).slice(0, -6) + " (all day)" : Clock.show(w);
}

// how an offer stands, for the model
function offer_outcome(o: Offer, now: number, tz: string): string {
  const picked = o.pick === null || o.options[o.pick] === undefined ? "" : offer_time(o.kind, o.options[o.pick]);
  switch (o.state) {
    case "open": {
      return o.show > now ? "they will see it at " + Clock.now(o.show, tz) + "." : "waiting for their tap.";
    }
    case "taken": {
      return o.kind === "remind" ? "they tapped " + picked + ": it is scheduled (" + o.made + ")." : "they tapped " + picked + ": it was asked of their phone (" + o.made + "), which says how it went.";
    }
    case "refused": {
      return "they said no. Don't offer it again.";
    }
    case "lapsed": {
      return "closed: they wrote without tapping, which is no refusal (never say they said no). If their message answers it, do it yourself (remind, event or alarm); if not, it was left unscheduled.";
    }
    default: {
      return "closed: they never answered.";
    }
  }
}

// an offer's times still worth a tap, as the app shows them: `n` is the
// one to send back as `pick`
function offer_buttons(o: Offer, now: number): object[] {
  const out: object[] = [];
  o.options.forEach((option, n) => {
    if (option.until > now) {
      const w = o.kind === "alarm" ? TIME.exec(option.when)! : null;
      out.push(w === null ? { n, at: option.at, all_day: option.all_day } : { n, hour: Number(w[1]), minute: Number(w[2]) });
    }
  });
  return out;
}

// those past their `until` end unanswered, and old ended ones go
function offer_tidy(db: Database, user: string, now: number): void {
  db.query("update offers set state = 'expired', at = until where user = ? and state = 'open' and until <= ?").run(Number(user), now);
  db.query("delete from offers where user = ? and state <> 'open' and created < ?").run(Number(user), now - KEEP);
}

function offer_row(row: any): Offer {
  return {
    id: row.id, user: String(row.user), kind: row.kind, text: row.text, options: JSON.parse(row.opts), where: row.place, days: JSON.parse(row.days), tz: row.tz, src: row.src,
    show: row.show, pushed: row.pushed, until: row.until, state: row.state, pick: row.pick, made: row.made, at: row.at, told: row.told, created: row.created,
  };
}
