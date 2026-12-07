// Night
// =====
// When Elumem thinks a user's day over, unasked: once a night, in the small
// hours where the user is (HOURS, by their zone: Remind.ts), an agent of
// its own (Tools.ts's night role, its prompt night.txt) reads what was
// said since the night before, brings the profile and its own notes up to
// date (Profile.ts), keeps under `pensamentos` what it wants to bring up
// when they next write, and may schedule one follow-up of its own
// (Remind.ts). Nobody reads its reply: what it leaves is what the next
// turn starts from.
//
// This file is the calendar only: which users' night it is (Night.due),
// and when each was last looked at (`nights`: once in GAP, whatever the
// zone does; a look that found nothing to run counts, so a quiet user
// costs one query a night and no call). Server.ts Chat.night decides the
// rest with the chat at hand: nothing unless the user wrote since the
// last one, nothing they may not pay for.

import type { Database } from "bun:sqlite";
import { Clock } from "./Clock.ts";
import { Remind } from "./Remind.ts";

// Constants
// =========

// the hours of the user's night it runs in (from, before); the least
// between two of a user's; how often a process looks
const HOURS = [3, 5];
const GAP   = 20 * 36e5;
const TICK  = 10 * 60e3;

const DUE = `select u.id from users u left join members m on m.user = u.id left join nights n on n.user = u.id
  where coalesce(m.blocked, 0) = 0 and coalesce(n.at, 0) <= ? order by u.id`;

// Night
// =====

export namespace Night {

  export const SCHEMA = `
create table if not exists nights (user integer primary key, at integer not null);
create trigger if not exists nights_go after delete on users begin
  delete from nights where user = old.id;
end;
`;

  // when the user's night was last looked at (ms; 0: never)
  export function last(cloud: { db: Database }, user: string): number {
    if (!/^\d+$/.test(String(user))) {
      return 0;
    }
    return (cloud.db.query("select at from nights where user = ?").get(Number(user)) as { at: number } | null)?.at ?? 0;
  }

  export function mark(cloud: { db: Database }, user: string, now = Date.now()): void {
    if (/^\d+$/.test(String(user))) {
      cloud.db.query("insert into nights (user, at) values (?, ?) on conflict (user) do update set at = excluded.at").run(Number(user), now);
    }
  }

  // those of `mine` whose night it is now, not looked at since GAP (a
  // blocked user's: never)
  export function due(cloud: { db: Database }, now: number, mine: (user: string) => boolean = () => true): string[] {
    const users = (cloud.db.query(DUE).all(now - GAP) as { id: number }[]).map((row) => String(row.id));
    return users.filter(mine).filter((user) => {
      const hour = Clock.wall(now, Remind.zone(cloud, user)).h;
      return hour >= HOURS[0] && hour < HOURS[1];
    });
  }

  // every `tick`, each user due of `mine` is handed to `run`, one at a
  // time and each to its end (it marks them: Night.mark), so a process
  // thinks over one chat at once; answers what stops it
  export function start(cloud: { db: Database }, mine: (user: string) => boolean, run: (user: string) => unknown, tick = TICK): () => void {
    let busy = false;
    const look = async () => {
      if (busy) {
        return;
      }
      busy = true;
      try {
        for (const user of Night.due(cloud, Date.now(), mine)) {
          try {
            await run(user);
          } catch (err: any) {
            Night.mark(cloud, user);
            console.error("night: user " + user + " failed: " + (err?.stack ?? err));
          }
        }
      } catch (err: any) {
        console.error("night: " + (err?.stack ?? err));
      } finally {
        busy = false;
      }
    };
    const timer = setInterval(look, tick);
    return () => clearInterval(timer);
  }

}
