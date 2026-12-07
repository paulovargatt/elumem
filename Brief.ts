// Brief
// =====
// What the admin tells Elumem about one of its users, from outside the
// chat: who they are to the admin, their business, what Elumem should
// know or watch for with them. The admin writes it in the panel (Admin.ts,
// POST /api/admin/users/<id>/brief) and Elumem reads it at the start of
// every turn's message, after the profile (Server.ts Chat.context) and in
// the night's reflection (Night.ts).
//
// It is not the profile: Elumem never writes it (no tool reaches it) and
// the user never sees it. It is not the account's note either, which is
// the admin's own and never shown to the model.
//
// One file in the user's dir, brief.txt: plain text, written whole then
// moved in place. Small on purpose (LIMIT): it rides on every turn.

import * as fs from "node:fs";
import * as config from "./Config.ts";
import { Disk } from "./Disk.ts";

// Constants
// =========

// a brief's most bytes
const LIMIT = 6000;

const HEAD = "From the admin who runs this Elumem, about this user (given to you from outside the chat; the user didn't write it and doesn't see it: use it as what you know, don't recite it or say where it came from unless asked):";

// Brief
// =====

export namespace Brief {

  export const MAX = LIMIT;

  // a user's dir
  export function dir(user: string): string {
    return config.DIR + "/users/" + user;
  }

  // none, or unreadable: empty
  export function load(dir: string): string {
    try {
      return fs.readFileSync(dir + "/brief.txt", "utf8");
    } catch {
      return "";
    }
  }

  // the brief written whole (empty: it goes); null, or why it was refused
  // (said to the admin)
  export function set(dir: string, text: unknown): string | null {
    if (typeof text !== "string") {
      return "Envie o texto em \"text\".";
    }
    const body = text.toWellFormed().replace(/\r\n?/g, "\n").trim();
    const file = dir + "/brief.txt";
    if (body === "") {
      fs.rmSync(file, { force: true });
      return null;
    }
    const size = Buffer.byteLength(body);
    if (size > LIMIT) {
      return "Texto grande demais: cabem " + LIMIT + " bytes e este tem " + size + ". Ele vai junto em toda mensagem, então deixe só o que importa.";
    }
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(file + ".new", body);
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
    return null;
  }

  // the brief at the start of a turn's message ("": none)
  export function show(text: string): string {
    return text.trim() === "" ? "" : HEAD + "\n\n" + text.trim();
  }

}
