// Profile
// =======
// What Elumem holds for good, beside the chat. The chat's tree (Memory.ts)
// fades with age: a fact told once ends inside a line that stands for
// hundreds of messages, found again only if that line's words hint at
// it. Two small documents don't fade, each a few short sections Elumem
// writes itself (Skills.ts) and reads at the start of every turn's
// message (Server.ts Chat.context), past the view, so a change never
// rewrites a call's cached prefix:
//
// - the profile: what it knows of its user (who they are, their people,
//   their work, their routines, how they want to be spoken to);
// - its own notes: what it is to them (the opinions it gave, what it
//   promised, what they corrected, the jokes that are theirs), and under
//   `pensamentos` what it thought over while they were away (Night.ts),
//   to bring up when they next talk. They keep it one same someone
//   across years of turns that each start from nothing.
//
// A document is one file in the user's dir (profile.json, self.json):
// each section's text by its name, in the order they were made; written
// whole, then moved in place. Both are small on purpose (LIMITS): they
// ride on every turn, and a document that keeps everything says nothing.

import * as fs from "node:fs";
import { Disk } from "./Disk.ts";

// Types
// =====

// each section's text, by its name (lowercase)
export type Profile = Record<string, string>;

// which document: the user's profile, or Elumem's own notes
export type Doc = "profile" | "self";

// Constants
// =========

// a document's most sections, a section's most bytes, its most in all
const LIMITS: Record<Doc, { sections: number; section: number; all: number }> = {
  profile : { sections: 16, section: 1500, all: 6000 },
  self    : { sections: 8, section: 1000, all: 3000 },
};

// a section's name: a letter, then letters, digits, spaces, _ and -
const NAME = /^\p{L}[\p{L}\p{N} _-]{0,31}$/u;

const EMPTY = "The user's profile is empty: you don't know them yet.";
const NOTES = "Your own notes (yours alone: the user never sees them)";

// Profile
// =======

export namespace Profile {

  // none, or unreadable: empty
  export function load(dir: string, doc: Doc = "profile"): Profile {
    try {
      const got = JSON.parse(fs.readFileSync(dir + "/" + doc + ".json", "utf8"));
      const ok = got !== null && typeof got === "object" && !Array.isArray(got);
      return ok ? Object.fromEntries(Object.entries(got).filter(([, v]) => typeof v === "string")) as Profile : {};
    } catch {
      return {};
    }
  }

  export function save(dir: string, profile: Profile, doc: Doc = "profile"): void {
    const file = dir + "/" + doc + ".json";
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(file + ".new", JSON.stringify(profile));
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
  }

  // a section's whole text set (empty: the section goes); what to tell
  // the model, and whether it was refused
  export function set(dir: string, section: string, text: string, doc: Doc = "profile"): { text: string; fail: boolean } {
    const name = String(section ?? "").trim().toLowerCase().replace(/\s+/g, " ");
    const body = String(text ?? "").toWellFormed().trim();
    const profile = Profile.load(dir, doc);
    const most = LIMITS[doc];
    if (!NAME.test(name)) {
      return { text: "No section \"" + name + "\": a name is a few words, starting with a letter.", fail: true };
    }
    if (body === "") {
      const had = name in profile;
      delete profile[name];
      if (had) {
        Profile.save(dir, profile, doc);
      }
      return { text: had ? "Removed section " + name + "." : "No section " + name + " to remove.", fail: false };
    }
    if (Buffer.byteLength(body) > most.section) {
      return { text: "Too long: a section holds " + most.section + " bytes, this is " + Buffer.byteLength(body) + ". Keep what will matter in years, in fewer words.", fail: true };
    }
    const next = { ...profile, [name]: body };
    if (Object.keys(next).length > most.sections) {
      return { text: "Too many sections (" + most.sections + " at most): put this in one there is, or remove one.", fail: true };
    }
    const size = Buffer.byteLength(Profile.body(next));
    if (size > most.all) {
      return { text: "It would be " + size + " bytes, over its " + most.all + ": shorten this or another section first.", fail: true };
    }
    Profile.save(dir, next, doc);
    return { text: "Saved section " + name + " (" + Object.keys(next).length + " sections, " + size + " of " + most.all + " bytes).", fail: false };
  }

  // the sections as the model reads them
  export function body(profile: Profile): string {
    return Object.entries(profile).map(([name, text]) => "## " + name + "\n" + text).join("\n\n");
  }

  // the profile at the start of a turn's message; `name`: the user's, as
  // the admin wrote it in their account ("": none)
  export function show(profile: Profile, name = ""): string {
    const who = name.trim() === "" ? "" : " (their name in the account: " + name.trim() + ")";
    const body = Profile.body(profile);
    return body === "" ? EMPTY.replace(":", who + ":") : "The user's profile" + who + ":\n\n" + body;
  }

  // Elumem's own notes, after the profile
  export function notes(self: Profile): string {
    const body = Profile.body(self);
    return body === "" ? NOTES + " are empty." : NOTES + ":\n\n" + body;
  }

}
