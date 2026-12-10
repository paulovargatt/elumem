// Elumem
// ======
// The server's billing (Billing.ts open), composed of Elumem's parts: no
// one pays (Billing.free's shape, bills false), but every paid request is
// gated and written down (Usage.ts: wallet, refuse, balance); accounts
// are made by the admin only (Access.ts: a sign-in finds one, never makes
// one; a one-time code gives a phone its session); phones get pushes by
// FCM (Push.ts); the admin's page and routes are Admin.ts's. What the
// agent itself gained is beside the chat, wired by Server.ts: a profile
// of its user that doesn't fade (Profile.ts), the time where they are
// (Clock.ts), and reminders it schedules (Remind.ts; its tools for them,
// Skills.ts), whose tables are made here with the rest. Cloud.open
// runs it in every process (solo, workers, supervisor, tests), so it
// first brings cloud.db's own tables up to date (migrate: new tables and
// triggers only, upstream's are never altered; named steps run once, all
// in one immediate transaction so processes opening at once queue), then
// attaches the runtime settings (Settings.ts).
//
// A request not Cloud's own passes Hooks first (other systems telling of
// a user, Hooks.ts: an address of its own, no session), then Access
// (codes, /api/app; a signed-in
// one's session marked seen), then Push, then Remind (the app's
// reminders), then Pages (the pages Elumem wrote, Pages.ts), then Senses
// (what the phone tells, Senses.ts), then Hands (what the phone is asked
// to do, Hands.ts), then Offer (what Elumem offers to do, Offer.ts), then
// Heard (what the phone overheard for the night, Heard.ts), then Todo
// (the user's pending list, Todo.ts), then Admin;
// none: upstream's.
// The routes share a process's context: its gate, and the chats loaded
// here (Billing.start's map: empty in the supervisor and in tests).

import type { Database } from "bun:sqlite";
import { Billing, type Payee, type Wallet } from "./Billing.ts";
import type { Cloud } from "./Cloud.ts";
import type { Answer } from "./View.ts";
import { Access } from "./Access.ts";
import { Admin } from "./Admin.ts";
import { Push } from "./Push.ts";
import { Night } from "./Night.ts";
import { Pages } from "./Pages.ts";
import { Senses } from "./Senses.ts";
import { Hands } from "./Hands.ts";
import { Offer } from "./Offer.ts";
import { Heard } from "./Heard.ts";
import { Hooks } from "./Hooks.ts";
import { Morning } from "./Morning.ts";
import { Todo } from "./Todo.ts";
import { Remind } from "./Remind.ts";
import { Settings } from "./Settings.ts";
import { Usage } from "./Usage.ts";

// Types
// =====

export type Accounts = Omit<Cloud, "billing">;

// what Usage.open gives (WP3 implements; others call)
export type UsageCtl = {
  wallet     : (payee: Payee) => Wallet;
  refuse     : (user: string, usd: number) => Answer | null;
  balance    : (user: string) => Promise<void>;
  start      : (chats: Map<string, { socks: Set<unknown> }>) => void;
  invalidate : (user?: string) => void;   // no user: everyone (default limit changed)
  quota      : (user: string) => Quota;
};

// micro-USD; limit null: unlimited; pct round(100*spent/limit), or null
export type Quota = { month: string; blocked: boolean; limit: number | null; spent: number; pct: number | null };

// what the routes share in a process: the chats loaded here (Billing.start's
// map; empty until start, e.g. in the supervisor and in tests) and the gate
export type Ctx = { usage: UsageCtl; chats: Map<string, { socks: Set<unknown> }> };

// Constants
// =========

// future ALTERs and backfills: append only, each runs once by its name;
// never alter an upstream table
const STEPS: Array<[string, (db: Database) => void]> = [
  ["2026-12-members-backfill", (db) => db.query("insert or ignore into members (user, created) select id, ? from users").run(Date.now())],
];

// Elumem
// ======

export namespace Elumem {

  export function billing(cloud: Accounts): Billing {
    Elumem.migrate(cloud.db);
    Settings.attach(cloud.db);
    const usage = Usage.open(cloud);
    const ctx: Ctx = { usage, chats: new Map() };
    return {
      ...Billing.free(cloud),
      account : async (who) => Access.account(cloud, who),
      http    : async (req, user) => (await Hooks.http(cloud, req)) ?? (await Access.http(cloud, req, user, ctx)) ?? (await Push.http(cloud, req, user)) ?? (await Remind.http(cloud, req, user)) ?? (await Pages.http(req, user)) ?? (await Senses.http(req, user)) ?? (await Hands.http(req, user)) ?? (await Offer.http(cloud, req, user)) ?? (await Heard.http(req, user)) ?? (await Todo.http(req, user)) ?? (await Admin.http(cloud, req, user, ctx)),
      start   : (worker, _mine, chats) => {
        ctx.chats = chats;
        usage.start(chats);
        Settings.loaded(chats);
        if (worker === 0) {
          Access.bootstrap(cloud);
        }
      },
      balance : usage.balance,
      refuse  : usage.refuse,
      wallet  : usage.wallet,
    };
  }

  // cloud.db's tables, made or brought up to date; again: nothing
  export function migrate(db: Database): void {
    db.transaction(() => {
      db.exec("create table if not exists elumem_migrations (name text primary key, at integer not null)");
      db.exec(Settings.SCHEMA);
      db.exec(Access.SCHEMA);
      db.exec(Push.SCHEMA);
      db.exec(Usage.SCHEMA);
      db.exec(Admin.SCHEMA);
      db.exec(Remind.SCHEMA);
      db.exec(Night.SCHEMA);
      db.exec(Offer.SCHEMA);
      db.exec(Morning.SCHEMA);
      db.exec(Hooks.SCHEMA);
      for (const [name, run] of STEPS) {
        if (db.query("select 1 from elumem_migrations where name = ?").get(name) === null) {
          run(db);
          db.query("insert into elumem_migrations values (?, ?)").run(name, Date.now());
        }
      }
    }).immediate();
  }

}
