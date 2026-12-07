// Skills
// ======
// What Elumem's agent does beyond upstream's tools (Tools.ts takes them
// as its hooks' `skills`, the master's only: no subagent keeps the
// profile or schedules): it keeps its user's profile and its own notes
// (Profile.ts), schedules reminders (Remind.ts), the user's or its own,
// and finds a message of the chat by its words or its day (Recall.ts;
// only with the chat's memory at hand). The night's reflection (Night.ts)
// gets some of them (NIGHT): it cancels nothing, and what it schedules is
// always its own. prompt.txt
// says when to use each; a tool's own text says how. What a tool answers
// is for the model, in English as the rest of its tools; the reminder's
// text is the user's.

import type { Database } from "bun:sqlite";
import type { Out } from "./Agent.ts";
import { STR, INT, spec } from "./Machine.ts";
import type { Memory } from "./Memory.ts";
import { Profile } from "./Profile.ts";
import { Recall } from "./Recall.ts";
import { EVERY, MODES, Remind } from "./Remind.ts";
import { Settings } from "./Settings.ts";
import type { Skill } from "./Tools.ts";

// Constants
// =========

const PROFILE = "Write one section of the user's profile: what you know of them for good, shown to you at the start of every message. `text` is the section's whole new text (empty removes the section): rewrite it short and current, never append. Sections are yours to name, a few words each (as: identidade, pessoas, trabalho, rotina, saúde, gostos, metas, como falar).";
const SELF    = "Write one section of your own notes, shown to you after the profile at the start of every message, and never to the user: what you are to them (opinions you gave and hold, what you promised, what they corrected you on, the jokes and words that are yours and theirs, dates that mark your time together), and under \"pensamentos\" what to bring up when they next talk. `text` is the section's whole new text (empty removes it).";
const REMIND  = "Schedule a notification on the user's phone. `when`: their local time as YYYY-MM-DDTHH:MM, worked out from Now at the start of the message. `text`: with mode say (the default), what they will read, written to them and whole without the chat; with mode wake, a note to yourself: at that time you get it as a message starting \"[Agenda]\" and your reply is what reaches them. `every` repeats it. `own`: true for a follow-up they did not ask for; it wakes you, once, by day.";
const FOLLOW  = "Schedule one follow-up of your own: a note to yourself that wakes you at `when` (the user's local time as YYYY-MM-DDTHH:MM, by day, worked out from Now), as a message starting \"[Agenda]\"; what you reply then is what reaches the user's phone. `text`: what to ask or say then and why, with the ids of the messages it rests on.";
const LIST    = "The user's reminders pending, the soonest first, each with its id.";
const CANCEL  = "Cancel a pending reminder, by its id (reminders lists them). To change one, cancel it and schedule it anew.";
const RECALL  = "Search the whole chat for messages by their words, however old. `query`: a few distinctive words (a name, a place, a thing), all of which a message must hold; case and accents don't matter, a word of 4 letters or more also finds its longer forms (padaria: padarias), and \"quoted words\" must come together. Answers the best matches as `id · date · kind: excerpt`, but for the message you are answering; zoom(id, 1) gives one whole. `from` and `to` (the user's days, YYYY-MM-DD) narrow it. Nothing found: try other words for the same thing.";
const DAY     = "What was said on a day (the user's local date, YYYY-MM-DD): its messages' ids and the start of each of the user's. For \"what did I do last Tuesday\", or this day a year ago.";
const DATE    = { type: "string", description: "YYYY-MM-DD" };

const SPECS = [
  spec("profile", PROFILE, { section: STR, text: STR }, ["section", "text"]),
  spec("self", SELF, { section: STR, text: STR }, ["section", "text"]),
  spec("remind", REMIND, { when: STR, text: STR, every: { type: "string", enum: EVERY.filter((e) => e !== "") }, mode: { type: "string", enum: MODES }, own: { type: "boolean" } }, ["when", "text"]),
  spec("reminders", LIST, {}, []),
  spec("unremind", CANCEL, { id: INT }, ["id"]),
];

// those that read the chat itself, for a chat whose memory is at hand
const FIND = [
  spec("recall", RECALL, { query: STR, from: DATE, to: DATE, limit: INT }, ["query"]),
  spec("day", DAY, { date: DATE }, ["date"]),
];

// the night reflection's
const NIGHT = [
  ...SPECS.filter((t) => t.name === "profile" || t.name === "self"),
  spec("remind", FOLLOW, { when: STR, text: STR }, ["when", "text"]),
  ...SPECS.filter((t) => t.name === "reminders"),
];

// said with a reminder made while no phone of the user's takes pushes
const NO_PHONE = " No phone of theirs takes notifications now, so it will only show in the chat: tell them to turn notifications on in the app.";

// Skills
// ======

export namespace Skills {

  // a chat's: its user's, whose profile is in `dir`; mem: the chat's
  // memory (none: nothing reads the chat)
  export function of(cloud: { db: Database }, user: string, dir: string, mem: Memory | null = null): Skill {
    const find = mem === null ? [] : FIND;
    return { specs: [...SPECS, ...find], night: [...NIGHT, ...find], call: (name, args, night) => Skills.call(cloud, user, dir, name, args ?? {}, night, mem) };
  }

  // own: whatever it schedules is its own (the night's reflection)
  export function call(cloud: { db: Database }, user: string, dir: string, name: string, args: any, own = false, mem: Memory | null = null): Out | Promise<Out> {
    if (mem !== null && name === "recall") {
      return Recall.find(mem, Remind.zone(cloud, user), { query: args.query, from: args.from, to: args.to, limit: args.limit });
    }
    if (mem !== null && name === "day") {
      return Recall.day(mem, Remind.zone(cloud, user), args.date);
    }
    switch (name) {
      case "profile": {
        return Profile.set(dir, args.section, args.text);
      }
      case "self": {
        return Profile.set(dir, args.section, args.text, "self");
      }
      case "remind": {
        const mine = own ? { own: true } : { every: args.every, mode: args.mode, own: args.own === true };
        const made = Remind.add(cloud, user, { when: args.when, text: args.text, ...mine });
        if (typeof made === "string") {
          return { text: made, fail: true };
        }
        return { text: "Scheduled " + Remind.show(made) + " (" + made.tz + ")." + (Skills.phones(cloud, user) ? "" : NO_PHONE), fail: false };
      }
      case "reminders": {
        const all = Remind.list(cloud, user);
        return { text: all.length === 0 ? "No reminders pending." : all.map(Remind.show).join("\n"), fail: false };
      }
      case "unremind": {
        const id = Number(args.id);
        return Remind.cancel(cloud, user, id) ? { text: "Cancelled #" + id + ".", fail: false } : { text: "No reminder #" + args.id + " pending.", fail: true };
      }
      default: {
        return { text: "No tool " + name + ".", fail: true };
      }
    }
  }

  // whether a push would reach a phone of the user's now
  export function phones(cloud: { db: Database }, user: string): boolean {
    if (Settings.get().fcm.service_account === "") {
      return false;
    }
    return cloud.db.query("select 1 from fcm_tokens where user = ? limit 1").get(String(user)) !== null;
  }

}
