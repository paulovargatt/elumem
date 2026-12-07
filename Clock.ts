// Clock
// =====
// The time where a user is. A turn is told it (Server.ts Chat.context:
// the model has no clock of its own), and reminders are asked and kept in
// it (Remind.ts). A wall time is "YYYY-MM-DDTHH:MM" as a clock in a zone
// shows it (an IANA name; ZONE unless the user's app told another:
// Remind.ts zones). Intl does the zones' arithmetic, so no table of
// offsets lives here and a zone's DST is its own: a wall time a zone
// skips (its clocks jump over it) lands just past the jump, one it has
// twice is its first.

// Types
// =====

// a wall time: month 1-12, hour 0-23
export type Wall = { y: number; m: number; d: number; h: number; min: number };

// Constants
// =========

// where a user is until their app says (Usage.ts's months are its too)
export const ZONE = "America/Sao_Paulo";

const WALL = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::\d{2})?$/;
const NAME = /^[A-Za-z0-9_+\-\/]{1,64}$/;
const DAYS = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"];

// a zone's formatter, kept (making one is slow)
const FORMATS = new Map<string, Intl.DateTimeFormat>();

// Clock
// =====

export namespace Clock {

  // whether Intl knows the zone
  export function valid(tz: string): boolean {
    if (!NAME.test(tz)) {
      return false;
    }
    try {
      clock_format(tz);
      return true;
    } catch {
      return false;
    }
  }

  // what a clock in the zone shows at `ms`
  export function wall(ms: number, tz: string): Wall {
    const parts = clock_format(tz).formatToParts(new Date(ms));
    const get = (type: string) => Number(parts.find((p) => p.type === type)?.value ?? 0);
    return { y: get("year"), m: get("month"), d: get("day"), h: get("hour") % 24, min: get("minute") };
  }

  // when a clock in the zone shows `w`
  export function utc(w: Wall, tz: string): number {
    const flat = Clock.flat(w);
    const off = (ms: number) => Clock.flat(Clock.wall(ms, tz)) - ms;
    return flat - off(flat - off(flat));
  }

  // a wall time as if UTC's: for its arithmetic only
  export function flat(w: Wall): number {
    return Date.UTC(w.y, w.m - 1, w.d, w.h, w.min);
  }

  // null: not YYYY-MM-DDTHH:MM, or no such day or hour
  export function parse(text: string): Wall | null {
    const m = WALL.exec(String(text ?? "").trim());
    if (m === null) {
      return null;
    }
    const [y, mo, d, h, min] = m.slice(1).map(Number);
    const w = { y, m: mo, d, h, min };
    return Clock.text(Clock.wall(Clock.flat(w), "UTC")) === Clock.text(w) ? w : null;
  }

  export function text(w: Wall): string {
    const two = (n: number) => String(n).padStart(2, "0");
    return String(w.y).padStart(4, "0") + "-" + two(w.m) + "-" + two(w.d) + "T" + two(w.h) + ":" + two(w.min);
  }

  // 0: Sunday
  export function weekday(w: Wall): number {
    return new Date(Clock.flat(w)).getUTCDay();
  }

  // how many days month m of year y has
  export function days(y: number, m: number): number {
    return new Date(Date.UTC(y, m, 0)).getUTCDate();
  }

  // a wall time for a model to read: "Monday, 2026-12-07 09:00"
  export function show(w: Wall): string {
    return DAYS[Clock.weekday(w)] + ", " + Clock.text(w).replace("T", " ");
  }

  // `ms` as a clock in the zone shows it, for a model to read
  export function now(ms: number, tz: string): string {
    return Clock.show(Clock.wall(ms, tz));
  }

}

// Helpers
// =======

function clock_format(tz: string): Intl.DateTimeFormat {
  let format = FORMATS.get(tz);
  if (format === undefined) {
    format = new Intl.DateTimeFormat("en-US", { timeZone: tz, hourCycle: "h23", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" });
    FORMATS.set(tz, format);
  }
  return format;
}
