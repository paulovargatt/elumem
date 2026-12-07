# Elumem — o que toda sessão precisa saber

Responda sempre em **português do Brasil**. O dono é o Paulo.

## O produto

Elumem é um "segundo cérebro" de memória eterna para o Paulo e alguns amigos ou donos de negócio. Cada pessoa tem a sua memória. É um fork do UniiChat (o README.md é o original do upstream): um chat que nunca acaba, resumido numa árvore de memória.

Decisões do Paulo, que não devem ser reabertas:

- **Cadastro fechado.** Só o admin cria logins. Quem entra digita um código de uso único `XXXX-XXXX`, que vale 7 dias.
- **Uma chave de API só**, do servidor, controlada pelo Paulo. Funciona em dois modos, trocáveis no painel admin junto com as chaves: Anthropic direto ou OpenRouter.
- **Painel admin** em `/admin`: uso e custo por usuário, limites, bloqueio, chaves, modo, push.
- **App Android nativo** (Kotlin/Compose, sem WebView): voz com transcrição, compartilhar para o app, push nativo via FCM.
- **Privacidade/LGPD fora de escopo**: é um projeto pessoal, de uso privado.
- **Design:** light mode "B · Luz". A marca é "Anéis de luz": discos translúcidos em volta de um núcleo índigo aceso, com o wordmark "elumem". O Paulo ainda não confirmou essa marca em definitivo.

## Onde fica cada coisa

**Servidor:** Bun 1.4.5 + TypeScript, sem dependências npm.

- Arquivos do upstream: `Server.ts`, `Cloud.ts`, `Memory.ts`, `Tools.ts` etc.
- Arquivos do Elumem:
  - `Elumem.ts`: conecta as partes abaixo ao upstream via `Billing.open`.
  - `Access.ts`: códigos e sessões.
  - `Admin.ts` + `web/admin.html`: o painel.
  - `Settings.ts`: configurações no banco e chaves mascaradas.
  - `Provider.ts`: Anthropic, OpenRouter e transcrição.
  - `Usage.ts`: uso e limites, com o mês no horário de Brasília.
  - `Push.ts`: FCM HTTP v1. O estilo padrão é `data`.
  - `Cli.ts`: ferramentas do admin pela linha de comando.
  - `Profile.ts`: dois documentos que não somem com o tempo, mostrados ao modelo no início de cada turno: o perfil do usuário (`users/<id>/profile.json`, até 6 KB) e as notas do próprio Elumem (`self.json`, até 3 KB; a seção `pensamentos` guarda o que ele quer puxar na próxima conversa). O usuário nunca vê as notas.
  - `Clock.ts`: hora no fuso do usuário. O fuso padrão é `America/Sao_Paulo`; o app envia o dele em `/ws?tz=`.
  - `Remind.ts`: lembretes (tabelas `reminders` e `zones`) e o relógio que os dispara a cada 15 s. Modo `say` entrega o texto sem chamar a IA; modo `wake` acorda o Elumem com uma nota `[Agenda]`.
    - Iniciativa própria (`own`): um retorno que ninguém pediu. Sempre `wake`, uma vez só, entre 8h e 22h do usuário, no máximo 3 por semana. Depois de 2 sem resposta do usuário, o próximo é descartado sem ser dito (`Chat.remind`); o mesmo acontece se o limite de gasto estourou.
    - Entrega confirmada: cada lembrete `say` dito vira uma linha em `firings`. Se o app daquele usuário já pediu `GET /api/reminders` alguma vez (tabela `apps`), o push é reenviado até 3 vezes enquanto ninguém confirmar: 2, 10 e 30 min depois do envio anterior. Um app antigo, que nunca pede a lista, recebe um push só, como antes.
    - Rotas do app (`Remind.http`, só com sessão):
      - `GET /api/reminders`: os lembretes pendentes, sem os próprios do Elumem, cada um com `ahead` (os próximos horários, para o alarme local do celular; só os de modo `say` devem virar alarme, porque o texto de um `wake` é uma nota para o Elumem), e `unseen` (ditos nas últimas 24 h e não confirmados).
      - `POST /api/reminders/seen`: `{id}` do disparo. Ou `{reminder, due}`, a partir de 60 s antes da hora, quando o alarme do celular mostrou primeiro: nesse caso o servidor não envia push.
      - `POST /api/reminders/snooze`: `{id, minutes}` (id do disparo) ou `{reminder, due, minutes}`, de 1 min a 7 dias. Cria um lembrete novo e confirma o antigo.
      - `POST /api/reminders/cancel`: `{id}` do lembrete.
    - O push de lembrete leva `rid`, `due` e `fid` nos dados, e a tag da notificação é `elumem-reminder-<rid>-<due>`. O alarme local do app deve usar a mesma tag, para a notificação não aparecer duas vezes.
  - `Night.ts` + `night.txt`: reflexão noturna. Entre 3h e 5h do fuso do usuário, uma vez por noite (tabela `nights`), e só se ele escreveu desde a noite anterior, um agente próprio (papel `night` em `Tools.ts`) relê o dia, atualiza perfil e notas e pode agendar um retorno próprio. Não deixa mensagem no chat, não aparece no app e não é retomado após um restart. Custa uma chamada de agente por usuário ativo por noite; `UNII_NIGHT=off` desliga.
  - `Recall.ts`: busca na memória. `recall(palavras)` acha mensagens pelo texto, sem diferenciar acento nem maiúscula, e `day(data)` lista o que foi dito num dia do usuário. O índice fica em `users/<id>/recall.db` (FTS5 do SQLite), é atualizado a cada busca e pode ser apagado: ele se refaz a partir do chat. Não indexa chamadas de ferramenta nem as saídas delas, e a busca ignora o turno em andamento.
  - `Skills.ts`: as ferramentas `profile`, `self`, `remind`, `reminders`, `unremind`, `recall` e `day` do agente. A reflexão noturna recebe `profile`, `self`, `remind` (sempre próprio), `reminders`, `recall` e `day`.
  - As ferramentas de computador do upstream (`shell`, `read`, `write`, `edit`, `computer`) só são listadas quando há um terminal conectado, o que não acontece no Elumem.
- Dados: SQLite `cloud.db` e chats em JSONL, em `UNII_DIR/users/<id>`.
- Estilo: cada arquivo começa com um comentário de cabeçalho. Siga o estilo do arquivo que está editando.

**Android:** fica em `android/`, pacote `com.paulo.elumem`.

- Versões: Kotlin 2.4, Compose BOM 2026.12, AGP 9.3, minSdk 28, targetSdk 36.
- O endereço do servidor é definido na compilação: `-PelumemServer=https://...`.
- O Firebase é inicializado com a configuração que o servidor envia, então o app não usa `google-services.json`.
- Lembretes no celular (`push/Reminders.kt`, `push/ReminderReceiver.kt`, `ui/screens/RemindersScreen.kt`):
  - O app guarda a lista do servidor e arma um alarme próprio (AlarmManager) para cada lembrete de modo `say`, então ele toca sem internet. Os alarmes são rearmados quando o celular reinicia ou o app é atualizado. O que venceu nas últimas 24 h com o celular desligado (ou com o alarme atrasado pelo sistema) é mostrado ao rearmar, mesmo sem rede: só o horário mais recente de cada lembrete.
  - Um lembrete é uma notificação só, venha pelo alarme, pelo push, pelo push repetido ou pela lista: a tag é `elumem-reminder-<rid>-<due>`, id 0. O que o celular mostra ele confirma ao servidor; sem rede, a confirmação fica guardada e vai por um job do WorkManager.
  - A notificação tem "Feito" e "Adiar 1h". O adiar é feito no servidor; se ele não responder, o próprio celular mostra o mesmo lembrete de novo em 1 hora.
  - A lista é buscada ao abrir o app, ao voltar para a frente, ao fim de cada turno, quando chega um push e quando um alarme toca.
  - A tela "Lembretes" abre por Ajustes e só lista e cancela. Criar lembrete continua sendo pela conversa.
  - Limite conhecido: um lembrete cancelado em outro aparelho ainda toca neste se o app não buscou a lista depois do cancelamento.

**Deploy:** em `deploy/`. Docker + Caddy é opcional. A produção usa `deploy/vm/` (systemd, sem Docker).

## Comandos

```sh
# testes do servidor: rode no Linux (WSL Ubuntu); no Windows, 4 testes do upstream falham por EPERM/EBUSY
wsl -d Ubuntu -e bash -c "rsync -a --delete --exclude android --exclude .git --exclude dist /mnt/c/Users/Paulo/projects/elumem/ ~/elumem-test/ && cd ~/elumem-test && find . -type f \( -name '*.md' -o -name '*.txt' -o -name '*.ts' \) -exec sed -i 's/\r$//' {} + && ~/.bun/bin/bun test --isolate"

# Android (JAVA_HOME = o JBR do Android Studio)
cd android && ./gradlew testDebugUnitTest
./gradlew assembleRelease -PelumemServer=https://elumem.automamkt.com   # APK em app/build/outputs/apk/release/
```

**Chave de assinatura do APK:** fica em `~/.elumem-keys/`, com `elumem-release.jks` e `keystore.properties`. Ela **não vai para o git**. Copie a pasta à mão para a máquina nova. Sem a mesma chave, o celular não aceita a atualização e cada pessoa precisa desinstalar e entrar de novo com um código. A memória não se perde, porque fica no servidor.

O `RecorderServiceTest` às vezes falha por questão de tempo e passa ao rodar de novo.

## Produção

- **Endereço:** https://elumem.automamkt.com
- **Máquina:** uma VM Ubuntu 24.04 da ServerSpace em São Paulo (1 vCPU, 2 GB), **compartilhada com a "Trama"**, que é produção do Paulo e guarda compras. O IP está no painel da ServerSpace; peça ao Paulo.
- **Acesso SSH:** só por chave, com o usuário `paulo` (sudo sem senha). No Windows do Paulo, use o `C:\Windows\System32\OpenSSH\ssh.exe -o BatchMode=yes` (a chave `~/.ssh/trama_prod` está no ssh-agent). O ssh do Git Bash não enxerga o agent.
- **Entrada pública:** só pelo Cloudflare Tunnel `trama-origem`, na rota `elumem.automamkt.com → http://localhost:8788`. O firewall só abre a porta 22.
- **Serviço:** `elumem.service`, usuário `elumem`, binário `/opt/elumem/elumem` (Bun embutido, `bun build --compile`).
  - Dados em `/var/lib/elumem`; configuração em `/etc/elumem.env` (root 600, sem segredos). As chaves de API ficam no `cloud.db`.
  - O serviço tem teto `MemoryMax=400M` e sandbox systemd.
- **Atualizar:**
  1. `deploy/vm/build.sh` no WSL.
  2. `scp` dos binários e do `elumem.service` para `/tmp/elumem-upload`.
  3. `sudo bash -s https://elumem.automamkt.com < deploy/vm/install.sh`.
  - Os passos completos estão em `deploy/README.md`, seção "Sem Docker". O instalador guarda a versão anterior como `*.prev`.
- **Admin:**
  - Código novo: `elumem-cli code paulo` na VM. Outros comandos: `add`, `list`, `block`, `unblock`, `backup`.
  - Depois de 5 códigos errados, aquela rede fica bloqueada por 15 minutos (tabela `code_fails`).
  - Um código já usado (por exemplo, no navegador) não serve mais no app.

### Regras da VM (combinadas com o Paulo e com a sessão da Trama)

- **Nunca toque em nada da Trama:**
  - `trama-rt.service`, `/etc/trama-rt.env`, `/opt/trama-rt`, `/var/lib/trama-rt`
  - Litestream (`/etc/litestream.yml`) e o cloudflared
  - o bucket R2 `trama-backup` e o token dele
- **Não reinicie a VM nem apague contas** (root, tmpuser) sem combinar com o Paulo e com a Trama. Há um reboot pendente para o kernel 6.8.0-151, e a decisão é do Paulo.
- **Não abra portas nem coloque a VM no Tailscale.**
- **Nunca imprima segredos.** Para olhar um `.env`, use só `cut -d= -f1`. Valores de arquivos vão pelo stdin do ssh, nunca pela linha de comando.
- **Não compile nem use git no servidor:** compile no PC e envie o artefato.

## Estado em 2026-12-07 e o que falta

**Leia primeiro o `ANDAMENTO.md`**: ele diz o que foi feito por último, o que ainda não foi visto num celular nem com um modelo de verdade, e a ordem dos próximos passos.

- **Produção em 2026-12-07:** o servidor publicado é o do commit `1bc5a97` (tudo o que está descrito abaixo). A versão anterior ficou na VM como `*.prev`, e há uma cópia do banco de antes da atualização em `/var/lib/elumem/backup/cloud-antes-2026-12-07.db`.

- O servidor está no ar e o Paulo já entrou no admin e cadastrou a chave.
- O APK release 0.2.0 (versionCode 2) foi gerado em 2026-12-07, assinado com a chave de `~/.elumem-keys/` e apontando para a produção. Nenhum APK foi confirmado num celular de verdade ainda.
- Uma auditoria de segurança encontrou 0 problemas críticos ou altos. As correções estão em produção desde 2026-12-07:
  - as rotas de login por email/terminal do upstream respondem 404;
  - corpo de requisição limitado a 64 KB, salvo `/api/act`;
  - limites por tipo de envio: mensagem com até 20 imagens de 20 MB, voz até 25 MB, importação até 100 MB;
  - imagens acima de 16 megapixels são recusadas antes de decodificar;
  - no máximo 4 subagentes por `spawn`;
  - cabeçalhos de segurança e erros 500 genéricos;
  - sandbox systemd mais forte (exposição 1.3);
  - no Android, o endereço do servidor só pode ser trocado em build de debug, e o app só aceita imagens compartilhadas por `content://`.
- Perfil, relógio, lembretes, notas próprias, iniciativa própria, reflexão noturna e a persona no `prompt.txt` foram escritos em 2026-12-06 e estão em produção desde 2026-12-07, assim como a busca na memória (`Recall.ts`). Os testes ficam em `Remind.test.ts`, `Night.test.ts` e `Recall.test.ts`. A entrega confirmada dos lembretes (`firings`, rotas `/api/reminders`) veio depois, no servidor e no app. A parte do app (alarme local, confirmação, "Feito" e "Adiar 1h", tela Lembretes, canal "Lembretes", rótulos das ferramentas, envio do fuso) compilou e passou nos testes em 2026-12-07 (`RemindersTest.kt`, `RemindersShotTest.kt`; 185 testes no app, lint sem erros), mas **nunca tocou num celular de verdade**. Ao atualizar, publique o servidor antes do APK: um APK novo com servidor antigo não quebra, mas fica sem lista e sem alarme local.
- O comportamento com um modelo de verdade ainda não foi visto: a persona, a entrevista do perfil e a qualidade da reflexão noturna só foram testadas com um provedor simulado. Leia o log de uma noite em `users/<id>/docs/agent/` antes de liberar para os amigos, e defina o limite mensal padrão antes de ligar a reflexão para todos.
- App Android, fluidez e modo escuro (2026-12-06; compilou e passou nos testes em 2026-12-07, **nunca visto num celular**). O modo escuro é ligado por uma lâmpada na barra do chat (`ui/components/Lamp.kt`), com revelação circular a partir do bulbo (`ui/theme/ThemeReveal.kt`). Nunca segue o sistema, e o padrão é sempre claro.
  - As cores de `Lumen` são getters sobre `LumenMode` (`ui/theme/Tokens.kt`, `LumenMode.kt`). Não guarde uma cor `Lumen.X` em `val` de topo nem em `remember` sem a chave do modo.
  - Paletas: `Lumen.Light` ("B · Luz") e `Lumen.Dark` ("B · Noite"). No escuro, os botões preenchidos têm texto escuro (#0B0E2A) sobre índigo claro, por contraste (aprovado pelo Paulo).
  - Movimento em `ui/theme/Motion.kt`. Entrada das mensagens novas, badge de não lidas, visualizador de imagem com zoom, "Copiado", fade do texto em streaming, hápticos por ação.
  - Os testes (`ThemeTest`) gravam as capturas `N-*` do escuro em `android/app/build/shots`. Falta conferir no celular a lâmpada, o zoom de imagem e o copiar.
- Segunda leva de endurecimento (em produção desde 2026-12-07; os testes do servidor e do app passam com ela, mas ela não tem testes próprios no servidor):
  - Servidor: "salas" de memória para trabalho pesado (`Memory.room`: imagem/importação e voz), no máximo 2 áudios no transcritor, 16 envios com corpo ao mesmo tempo (4 por usuário), 1 importação sendo lida e 2 sendo resumidas, até 100 mil mensagens por importação; o espaço em disco é reservado por envio; o transcritor tem limite de 90 s e uma resposta cortada vira erro, sem cobrança; erros internos de um `act` e do admin respondem um texto genérico e vão para o log.
  - Web (`web/src/main.ts`, com o `web/app.js` gerado): a página só explica o acesso por código; imagens são reduzidas para 2048 px antes do envio, até 20 por mensagem.
  - Android: até 20 imagens por mensagem; GIF acima dos limites do servidor vai como primeiro quadro; a cópia crua de uma imagem nunca sobra no cache; build release só aceita servidor `https://` e, sem `-PelumemServer`, aponta para a produção.
  - Deploy: o `install.sh` guarda a unit anterior como `elumem.service.prev` e completa um `/etc/elumem.env` antigo com `UNII_IP_HEADER`.
- **Pendências:**
  - Firebase: o Paulo cria o projeto `com.paulo.elumem` e envia o `service-account.json` e o `google-services.json` em admin → Push.
  - Backup para fora da VM: ainda não existe. Use restic ou rclone com bucket e token próprios, nunca o `trama-backup`. O Litestream não cobre os chats em JSONL.
  - Definir no admin um **limite mensal padrão** e um teto de gasto no painel do provedor da chave. Hoje o padrão é ilimitado.
  - Rodar `bun smoke.ts` com chaves reais.
  - Bloquear um usuário não encerra as sessões dele. Para cortar o acesso, use "Encerrar sessões".
- Commit e push só quando o Paulo pedir.
