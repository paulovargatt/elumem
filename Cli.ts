// Cli
// ===
// The admin's tools from a shell (SSH, `docker compose exec elumem bun
// Cli.ts …`), beside the running server: the same cloud.db (UNII_DIR),
// opened as the server opens it (Cloud.open: WAL, a writer waits its
// turn; Elumem's tables brought up to date). A login's code, a new login
// (with its code), the list, a block or unblock, and a consistent copy
// of the db while it serves (VACUUM INTO). A running server sees a block
// within a minute (its gate's age, Usage.ts), at once on the login's next
// /api/app; a code works at once. Output in pt-BR; exit 0, or 1 with why.

import * as fs from "node:fs";
import * as path from "node:path";
import { Access, type Member } from "./Access.ts";
import { Cloud } from "./Cloud.ts";
import * as config from "./Config.ts";

// Constants
// =========

const USAGE = `uso: bun Cli.ts <comando>

  code <login>                      gera um código de acesso novo (vale 7 dias)
  add <login> [nome...] [--admin]   cria o login e mostra o código dele
  list                              lista os logins
  block <login>                     bloqueia o login
  unblock <login>                   desbloqueia o login
  backup <arquivo>                  copia o cloud.db (consistente com o servidor rodando)

O banco é o de UNII_DIR (agora: ${config.DIR}).`;

// Cli
// ===

export namespace Cli {

  // a command's run on these accounts: what it prints, its exit code
  export function run(cloud: Omit<Cloud, "billing">, args: string[], out: (line: string) => void): number {
    const [cmd = "", ...rest] = args;
    const login = (rest[0] ?? "").trim().toLowerCase();
    const find = (): Member | null => {
      const row = cloud.db.query("select id from users where email = ?").get(login) as { id: number } | null;
      return row === null ? null : Access.member(cloud, String(row.id));
    };
    const code = (m: Member) => {
      const { code, expires } = Access.issue(cloud, m.id, "cli");
      out("Código de " + m.login + ": " + code + " (vale até " + new Date(expires).toLocaleString("pt-BR", { timeZone: "America/Sao_Paulo" }) + ")");
      out("Mensagem: Seu código do Elumem: " + code + " (vale 7 dias). Baixe o app e digite o código.");
    };
    switch (cmd) {
      case "code": {
        const m = find();
        if (m === null) {
          out("Login não encontrado: " + (login || "(vazio)") + ".");
          return 1;
        }
        code(m);
        return 0;
      }
      case "add": {
        const words = rest.slice(1).filter((w) => w !== "--admin");
        const made = Access.create(cloud, { login: rest[0] ?? "", name: words.join(" "), admin: rest.includes("--admin") });
        if ("error" in made) {
          out(made.error);
          return 1;
        }
        out("Criado: " + made.login + (made.admin ? " (admin)" : "") + ", id " + made.id + ".");
        code(made);
        return 0;
      }
      case "list": {
        const all = Access.members(cloud);
        if (all.length === 0) {
          out("Nenhum login ainda.");
          return 0;
        }
        out(["id", "login", "nome", "papel", "estado", "limite (US$/mês)", "sessões"].join("\t"));
        for (const m of all) {
          const sessions = Access.sessions(cloud, m.id).length;
          const limit = m.limit_micros === null ? "padrão" : m.limit_micros === -1 ? "ilimitado" : (m.limit_micros / 1e6).toFixed(2);
          const state = m.blocked ? "bloqueado" : Access.pending(cloud, m.id) !== null && sessions === 0 ? "código pendente" : "ativo";
          out([m.id, m.login, m.name || "-", m.admin ? "admin" : "membro", state, limit, String(sessions)].join("\t"));
        }
        return 0;
      }
      case "block":
      case "unblock": {
        const m = find();
        if (m === null) {
          out("Login não encontrado: " + (login || "(vazio)") + ".");
          return 1;
        }
        const done = Access.update(cloud, m.id, { blocked: cmd === "block" });
        if ("error" in done) {
          out(done.error);
          return 1;
        }
        out((cmd === "block" ? "Bloqueado: " : "Desbloqueado: ") + m.login + ".");
        return 0;
      }
      case "backup": {
        const file = rest[0] ?? "";
        if (file === "") {
          out("Diga o arquivo: bun Cli.ts backup /data/backup/cloud.db");
          return 1;
        }
        if (fs.existsSync(file)) {
          out("O arquivo já existe: " + file + ". Escolha outro nome.");
          return 1;
        }
        fs.mkdirSync(path.dirname(path.resolve(file)), { recursive: true });
        cloud.db.query("vacuum into ?").run(file);
        out("Cópia feita: " + file + ".");
        return 0;
      }
    }
    out(USAGE);
    return 1;
  }

}

// Main
// ====

if (import.meta.main) {
  if (!["code", "add", "list", "block", "unblock", "backup"].includes(process.argv[2] ?? "")) {
    console.log(USAGE);
    process.exit(1);
  }
  const file = path.join(config.DIR, "cloud.db");
  if (!fs.existsSync(file)) {
    console.error("Aviso: não havia cloud.db em " + config.DIR + "; um novo foi criado.");
  }
  let code = 1;
  try {
    const cloud = Cloud.open(() => {}, () => {}, async () => null);
    code = Cli.run(cloud, process.argv.slice(2), (line) => console.log(line));
    cloud.db.close();
  } catch (err: any) {
    console.error("Erro: " + (err?.message ?? err));
  }
  process.exit(code);
}
