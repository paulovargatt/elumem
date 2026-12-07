# Elumem — o que toda sessão precisa saber

Responda sempre em **português do Brasil**. O dono é o Paulo.

## O produto

Elumem é um "segundo cérebro" de memória eterna para o Paulo e alguns amigos ou donos de negócio. Cada pessoa tem a sua memória. É um fork do UniiChat (o README.md é o original do upstream): um chat que nunca acaba, resumido numa árvore de memória.

Decisões do Paulo, que não devem ser reabertas:

- **Cadastro fechado.** Só o admin cria logins. Quem entra digita um código de uso único `XXXX-XXXX`, que vale 7 dias.
- **Uma chave de API só**, do servidor, controlada pelo Paulo. Funciona em dois modos, trocáveis no painel admin junto com as chaves: Anthropic direto ou OpenRouter.
- **Painel admin** em `/admin`: uso e custo por usuário, limites, bloqueio, chaves, modo, push.
- **App Android nativo** (Kotlin/Compose, sem WebView): voz com transcrição, compartilhar para o app, push nativo via FCM.
  - **Única exceção ao "sem WebView"** (Paulo, 2026-12-07): uma tela só, isolada, que mostra as páginas interativas que o Elumem escreve (resumos e demos). Ela não tem acesso à sessão nem à rede, e nenhuma outra tela do app usa WebView.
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
  - `Brief.ts`: o que o admin conta ao Elumem sobre um usuário (`users/<id>/brief.txt`, até 6 KB), escrito no painel, no cartão "O que o Elumem sabe pelo admin" (`POST /api/admin/users/<id>/brief` com `{text}`). O modelo lê no início de cada turno, depois do perfil, e a reflexão noturna também. O usuário não vê o texto e nenhuma ferramenta do Elumem o altera. Não confunda com a "Nota" da conta, que é só do admin e nunca vai ao modelo.
  - `Senses.ts`: o que o celular conta sozinho ao Elumem, cada coisa só se o usuário ligou no app: a cidade onde ele está (nunca coordenadas: o app transforma a localização aproximada no nome da cidade) e a agenda dos próximos dias (título, horário e local de cada compromisso, nada mais).
    - Fica em `users/<id>/senses.json`. O modelo lê no início de cada turno, depois da nota do admin (`Chat.context`), e a reflexão noturna também. Nenhuma ferramenta altera.
    - Envelhece sozinho: a cidade vale como "onde está" por 2 dias sem confirmação, depois vira "visto por último em" e some aos 30 dias; a agenda some 3 dias depois da última leitura. São guardados até 40 compromissos e mostrados os dos próximos 7 dias (até 20).
    - Rota do app (`Senses.http`, só com sessão): `POST /api/senses` com `{place?, events?}`. Campo ausente fica como está; `null` apaga (o usuário desligou). `place` é `{city, region, country}`; cada item de `events` é `{title, start, end, all_day, where}`, com horas em ms (dia inteiro: meias-noites em UTC, como a agenda do Android guarda).
  - `Hands.ts`: o que o Elumem pede ao celular para fazer nos apps do próprio aparelho: um compromisso na agenda (`event`) ou um alarme no relógio (`alarm`). São só pedidos, numa fila que o app esvazia; nada supõe um celular sempre conectado (não é o mecanismo de "device" do upstream).
    - Fica em `users/<id>/hands.json`: os pedidos dos últimos 7 dias e quando o app olhou a fila pela última vez. No máximo 10 esperando.
    - A ferramenta espera até 6 s pela resposta do celular, para o Elumem poder dizer "pronto" com verdade. O que chegar depois disso aparece no início de um turno seguinte (`Hands.show` em `Chat.context`), junto com o que ainda espera; o que a ferramenta já devolveu não é repetido.
    - Um pedido tem prazo (`until`): evento, 24 h; alarme que toca uma vez, até a próxima vez que aquela hora chegar (criado depois, tocaria um dia atrasado). Passado o prazo ele não é mais entregue e o Elumem é avisado.
    - Um push de tipo `hands`, sem título nem corpo, só manda o app olhar a fila. Um app antigo descarta esse push.
    - Rotas do app (`Hands.http`, só com sessão): `GET /api/hands` (o que espera) e `POST /api/hands/done` com `{id, ok, note}`. A `note` é texto do app para o modelo, em inglês.
    - O Elumem não altera nem apaga o que o celular já fez. A reflexão noturna não tem essas ferramentas.
  - `Offer.ts`: sugestões. Quando o usuário diz que precisa de algo e não dá hora ("preciso comprar ração"), o Elumem oferece agendar: um lembrete (`remind`), um compromisso (`event`) ou um alarme (`alarm`), com um ou dois horários que ele mesmo escolhe. O usuário não digita nem configura nada: toca num horário ou em "não".
    - Ferramenta `offer(kind, text, when[], where?, days?)`. Na conversa, a sugestão aparece na hora, como cartão acima do campo de texto. Na reflexão noturna, ela é mostrada às 9h do usuário, por um push de tipo `offer` (o relógio de `Offer.start` olha a cada 60 s).
    - Tabelas `offers` e `offer_apps` no `cloud.db`. Estados: `open`, `taken`, `refused`, `lapsed` (o usuário escreveu sem tocar) e `expired`. Uma sugestão vale até 48 h depois de mostrada, ou até o último horário dela passar.
    - Um toque faz a coisa no servidor, sem chamar a IA: lembrete via `Remind.add` (modo `say`), compromisso e alarme via `Hands` (mais o push `hands`). Dois toques na mesma sugestão fazem uma coisa só.
    - Se o usuário escreve em vez de tocar, as sugestões abertas fecham (`Offer.wrote`, em `Chat.call`) e o Elumem lê a mensagem como resposta. Como cada sugestão terminou é dito ao modelo uma vez, no início de um turno (`Offer.show` em `Chat.context`, `Offer.heard`).
    - Freios: na conversa, no máximo 2 abertas e 6 por dia; na noite, 2 por noite e 5 por semana, e nenhuma depois de 2 sugestões noturnas seguidas sem resposta; o que foi recusado não é oferecido de novo por 30 dias; só é oferecido a quem tem um app que já pediu `GET /api/offers`.
    - Rotas do app (`Offer.http`, só com sessão): `GET /api/offers` (as abertas, cada uma com os horários que ainda valem), `POST /api/offers/take` com `{id, pick}` e `POST /api/offers/refuse` com `{id}`. Uma sugestão que não vale mais responde 409 com o texto em português.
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
  - `Pages.ts`: as páginas que o Elumem escreve para o usuário olhar (resumo, comparativo, plano com caixas de marcar, calculadora pequena). Cada página é um documento HTML inteiro, com CSS e JavaScript embutidos.
    - Ficam em `users/<id>/pages`: um `<nome>.html` por página e um `index.json` com título, data e tamanho. Limites: 100 páginas por usuário, 100 KB por página, título de até 120 caracteres, nome só com minúsculas, dígitos e hífen (até 40).
    - O HTML é do modelo, então roda trancado onde for aberto: os scripts da própria página rodam, mas nada sai para a rede e nada alcança a sessão. No navegador isso vem do CSP que o servidor envia (`sandbox allow-scripts allow-modals; default-src 'none'; ...`); no app, da tela isolada descrita abaixo.
    - Rotas do app (`Pages.http`, só com sessão): `GET /api/pages` (lista, a mais nova primeiro), `GET /api/pages/<nome>` (o documento, com o CSP) e `POST /api/pages/delete` com `{name}`.
  - `Skills.ts`: as ferramentas `profile`, `self`, `remind`, `reminders`, `unremind`, `page`, `pages`, `event`, `alarm`, `offer`, `recall` e `day` do agente. `page(name, title, html)` grava ou reescreve uma página (HTML vazio apaga); `pages` lista, ou devolve o HTML de uma. A reflexão noturna recebe `profile`, `self`, `remind` (sempre próprio), `reminders`, `offer` (mostrada de manhã), `recall` e `day`, e nunca escreve páginas.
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
- Sentidos no celular (`senses/Senses.kt`):
  - Ajustes → "O que o Elumem percebe" tem duas chaves, desligadas por padrão: "Onde estou" (`ACCESS_COARSE_LOCATION`, só localização aproximada) e "Minha agenda" (`READ_CALENDAR`). Cada uma pede a permissão do Android na hora de ligar.
  - O app envia o que tem ao entrar e ao voltar para a frente, no máximo a cada 30 minutos. Com o app fechado, só a agenda é enviada (job do WorkManager a cada 12 h); a cidade nunca é lida em segundo plano.
  - Desligar uma chave, ou tirar a permissão nos ajustes do Android, manda o servidor esquecer; se ele não responder, o pedido é repetido no envio seguinte. Sair da conta apaga as escolhas.
  - A cidade vem do `Geocoder` do aparelho (pt-BR). Da agenda saem só eventos visíveis, não cancelados e não recusados, dos próximos 14 dias (até 40).
- Build de debug: o pacote é `com.paulo.elumem.dev` e o nome é "Elumem dev", então ele fica ao lado do app de verdade no mesmo celular. Para apontar para o servidor do PC: `./gradlew installDebug -PelumemServer=http://localhost:8788` e `adb reverse tcp:8788 tcp:8788`.
- Mãos no celular (`hands/Hands.kt`):
  - O app busca a fila ao entrar, ao voltar para a frente, ao fim de cada turno, quando chega o push `hands` e enquanto uma chamada `event` ou `alarm` está em andamento no chat.
  - Compromisso: gravado direto na agenda principal do aparelho (a primeira visível e gravável, a principal da conta antes), com o lembrete padrão dela. Precisa de `READ_CALENDAR` e `WRITE_CALENDAR`; o Android pergunta quando chega o primeiro pedido, com o app na frente. Recusou: o Elumem é avisado. Com a permissão já dada, grava mesmo com o app fechado.
  - Alarme: criado pelo app de relógio do aparelho (`ACTION_SET_ALARM` sem abrir a tela dele, permissão `SET_ALARM`). O Android só deixa chamar outro app com o Elumem na frente; até lá o pedido fica no servidor.
    - O app de relógio é sempre chamado pelo nome (`PhoneClock.pick`, com `<queries>` no manifesto): se houver um só, é ele; se houver vários, o do próximo alarme a tocar (o que a pessoa usa), senão o que veio com o aparelho. Sem isso, um celular com dois apps de relógio abre a tela "abrir com" e nenhum alarme é criado.
    - O relógio não responde de volta: o que o Elumem recebe é "entregue ao app de relógio X", não uma confirmação.
  - Quem já ligou "Minha agenda" não vê pedido de permissão para gravar: o Android concede a escrita junto, por ser o mesmo grupo.
  - O resultado de cada pedido fica guardado no aparelho até o servidor confirmar que ouviu, então uma resposta perdida nunca faz o celular repetir a ação.
- Sugestões no celular (`offers/Offers.kt`, `offers/OfferReceiver.kt`, `ui/screens/OfferCards.kt`):
  - Na conversa, cada sugestão é um cartão acima do campo de texto (até 2 por vez): o que seria agendado, um botão por horário (o primeiro é o que o Elumem acha melhor) e um X para "Agora não". O toque vai ao servidor; o resultado aparece no aviso do topo do chat.
  - A lista é buscada ao entrar, ao voltar para a frente, ao fim de cada turno, quando aparece uma chamada `offer` no chat e quando chega o push.
  - O push `offer` vira uma notificação própria (canal "Lembretes", tag `elumem-offer-<id>`) com os mesmos botões. Lembrete e compromisso são feitos com o app fechado. Alarme, e compromisso sem a permissão da agenda, abrem o app antes, porque o Android só deixa chamar o relógio e pedir permissão com o app na frente.
  - Enviar uma mensagem tira os cartões da tela (o servidor fecha as sugestões do mesmo jeito). Um "Agora não" que o servidor não ouviu fica guardado e é repetido na busca seguinte.
- Páginas no celular (`ui/screens/PageScreen.kt`, `ui/screens/PagesScreen.kt`):
  - Quando o Elumem grava uma página, a chamada `page` aparece no chat como um cartão com o título e "Toque para abrir" (`ChatItem.Tool.page`, `PageCard` em `ChatRows.kt`). A lista de todas abre por Ajustes → "Páginas" e também apaga.
  - `PageScreen.kt` tem o **único WebView do app** (`PageSandbox`). O app busca o HTML com a sessão dele e entrega ao WebView por `loadDataWithBaseURL(null, ...)`, então a página não tem origem, cookie nem token. Rede bloqueada (`blockNetworkLoads`), sem acesso a arquivos nem a `content://`, sem armazenamento, sem janelas novas, e um CSP `<meta>` inserido logo depois do doctype. Toda navegação é descartada; um link `http/https` tocado pelo usuário abre no navegador do celular.
  - Não adicione ao WebView ponte JavaScript (`addJavascriptInterface`), cabeçalhos da sessão nem carregamento por URL: a tela existe para mostrar HTML que o modelo escreveu.

**Deploy:** em `deploy/`. Docker + Caddy é opcional. A produção usa `deploy/vm/` (systemd, sem Docker). O backup diário para fora da VM também fica lá (`backup.sh`, `elumem-backup.service`, `elumem-backup.timer`, `backup-install.sh`).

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

**Testar no celular do Paulo (adb):** o adb fica em `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe` e o aparelho (moto g56 5G) já autorizou este PC; ele precisa estar no cabo com a depuração USB ligada.

- Instale o APK **release** com `adb install -r`: ele tem a mesma assinatura do app instalado, então a sessão continua. Um APK de debug tem outra assinatura e exigiria desinstalar.
- Erro de um travamento: `adb logcat -b crash -d`. Tela: `adb exec-out screencap -p > arquivo.png`. Toque: `adb shell input tap x y`.
- A tela apaga rápido e um toque com ela apagada se perde: mande `adb shell input keyevent KEYCODE_WAKEUP` antes. Não digite o PIN nem mude ajustes do aparelho.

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

- **Produção em 2026-12-07:** o servidor publicado é o do commit `b090921` (tudo o que está descrito abaixo, incluindo páginas, sentidos, mãos, a nota do admin e as sugestões). A versão anterior (`6b32fd2`) ficou na VM como `*.prev`, e há uma cópia do banco de antes da atualização em `/var/lib/elumem/backup/cloud-antes-2026-12-07-c.db`.

- O servidor está no ar e o Paulo já entrou no admin e cadastrou a chave.
- O APK release 0.4.0 (versionCode 4) foi gerado em 2026-12-07, assinado com a chave de `~/.elumem-keys/` e apontando para a produção. Ele traz páginas, sentidos, mãos, a correção da lâmpada e as sugestões. **Ainda não foi instalado em nenhum celular** (o 0.3.0 também não foi); o do Paulo tem um 0.2.0 com a lâmpada corrigida.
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
  - Os testes (`ThemeTest`) gravam as capturas `N-*` do escuro em `android/app/build/shots`. A lâmpada foi conferida no celular em 2026-12-07; faltam o zoom de imagem e o copiar.
  - Dentro de `layer.record { }` (só o `ThemeRevealHost` usa) não leia a densidade do escopo: nada de `toPx()` nem `dp`. Meça fora e passe o valor em px.
- Páginas HTML, fase 3 do plano (servidor em produção desde 2026-12-07; app no APK 0.3.0): `Pages.ts`, as ferramentas `page` e `pages`, as rotas `/api/pages*`, a seção "Pages" do `prompt.txt` e, no app, o cartão no chat, a tela isolada e a lista em Ajustes. Suíte do servidor no Linux: 153 de 153 (`Pages.test.ts` tem 5). App: 194 testes, lint sem erros (`PagesTest.kt` tem 9). Uma prova num servidor real conferiu sessão, CSP, isolamento entre usuários e apagar. **Nunca vista num celular nem com um modelo de verdade**: falta ver se o modelo escreve páginas boas e enxutas, e como o WebView se comporta num aparelho. O cliente web não lista as páginas. Ao publicar, o servidor vai antes do APK.
- Nota do admin por usuário (`Brief.ts`; em produção desde 2026-12-07): testada no `Admin.test.ts` e no `Remind.test.ts` (o texto chega ao turno), e o cartão foi visto no painel com dados de exemplo. Suíte do servidor no Linux: 154 de 154.
- Sentidos, fase 4 do plano (servidor em produção desde 2026-12-07; app no APK 0.3.0): `Senses.ts`, a rota `/api/senses`, a seção "What you are told from outside" do `prompt.txt` e, no app, `senses/Senses.kt`, as duas chaves em Ajustes e as permissões `ACCESS_COARSE_LOCATION` e `READ_CALENDAR`. Suíte do servidor no Linux: 158 de 158 (`Senses.test.ts` tem 4). App: 206 testes, lint sem erros (`SensesTest.kt` tem 10). No celular do Paulo, com o build de debug apontado para um servidor local: o grupo aparece em Ajustes, o Android pede só a localização aproximada, e com as duas permissões dadas por ele a cidade (nomes, sem coordenadas) e a agenda chegaram ao servidor e viraram o texto do início do turno. **Falta ver** o que um modelo de verdade faz com elas, e o envio da agenda com o app fechado (job de 12 h).
- Mãos, fase 5 do plano (servidor em produção desde 2026-12-07; app no APK 0.3.0): `Hands.ts`, as ferramentas `event` e `alarm`, as rotas `/api/hands*`, o push `hands`, a seção "What the phone does for you" do `prompt.txt` e, no app, `hands/Hands.kt` e as permissões `WRITE_CALENDAR` e `SET_ALARM`. Suíte do servidor no Linux: 165 de 165 (`Hands.test.ts` tem 7). App: 218 testes, lint sem erros (`HandsTest.kt` tem 12). As rotas foram provadas num servidor de verdade no Linux, com sessão (fila, resposta, 401 sem sessão, o texto do turno seguinte). No celular do Paulo, com o build de debug e um servidor local, os pedidos postos direto na fila foram cumpridos: o compromisso foi gravado na agenda dele (lido de volta pelo próprio app) e o alarme foi criado pelo AMdroid, o app de despertador que ele usa, sem sair do Elumem. **Falta ver** com um modelo de verdade: se ele chama `event` e `alarm` na hora certa e se a espera de 6 s basta. Também não foi visto: o pedido de permissão da agenda num aparelho que nunca a deu, e o push `hands` com o app fechado. Cerca geográfica ficou para depois.
- Sugestões (servidor em produção desde 2026-12-07, commit `b090921`; app no APK 0.4.0): `Offer.ts`, a ferramenta `offer`, as rotas `/api/offers*`, o push `offer`, a seção "Offers" do `prompt.txt`, o passo 6 do `night.txt` e, no app, `offers/Offers.kt`, `offers/OfferReceiver.kt`, `ui/screens/OfferCards.kt` e a versão 0.4.0 (versionCode 4) no `build.gradle.kts`. Suíte do servidor no Linux: 175 de 175 (`Offer.test.ts` tem 10). App: 237 testes, lint sem erros (`OffersTest.kt` tem 16, `OffersShotTest.kt` tem 3; capturas `B-Conversa-sugestoes` e `N-Conversa-sugestoes`). As rotas foram provadas num servidor de verdade no Linux, com sessão: lista, toque que vira lembrete, toque que vira pedido à agenda, segundo toque recusado (409), 401 sem sessão, o freio de 2 abertas. **Nunca vistas num celular nem com um modelo de verdade**: falta ver se o modelo oferece na hora certa e sem exagero, se os horários que ele escolhe fazem sentido, a notificação das 9h com os botões e o toque no alarme abrindo o app. Ao publicar, o servidor vai antes do APK; um app antigo nunca recebe sugestão (o servidor só oferece a quem já pediu a lista). Cerca geográfica continua para depois, como mais um gatilho das sugestões.
- Backup para fora da VM, fase 6 do plano (**instalado na VM em 2026-12-07**): `deploy/vm/backup.sh`, `elumem-backup.service`, `elumem-backup.timer` e `backup-install.sh` (restic, cifrado, 05:30 de Brasília, 7 diárias + 4 semanais + 6 mensais). O painel mostra o último backup na Visão geral (`backup/last.json`, lido por `admin_backup` em `Admin.ts`). Passos e comandos de restauro em `deploy/README.md`, "Backup para fora da VM".
  - Na VM: restic 0.16.4 (pacote do Ubuntu), `/etc/elumem-backup.env` (root 600), `/opt/elumem/backup.sh`, as duas units e o cache em `/var/cache/elumem-backup`. O repositório fica no bucket R2 `elumem-backup`, com token só dele.
  - A primeira cópia foi feita na instalação e conferida: o snapshot tem a cópia do banco e os chats, sem o banco vivo nem os `recall.db`, e um restauro de prova devolveu o banco idêntico. **Ainda não foi visto** o timer disparar sozinho (primeira vez: 2026-12-08, 05:30 de Brasília) nem o `restic check` de domingo.
  - A senha do repositório só existe no arquivo da VM e com o Paulo (o arquivo original está em `~/.elumem-keys/elumem-backup.env` no PC dele). Sem ela o backup não abre. Ela tem 11 caracteres; dá para trocar sem refazer o backup (`restic key passwd`).
- **Travamento da lâmpada, corrigido em 2026-12-07 (no APK 0.3.0):** no APK 0.2.0 o app fechava ao trocar o tema, com `StackOverflowError`. A causa era um `2.dp.toPx()` dentro do bloco `layer.record { }` do `ThemeRevealHost`: ali a densidade do escopo aponta para ele mesmo e a leitura nunca retorna. A largura da borda agora é medida na composição. O `RevealTest.kt` entrega um quadro congelado ao host e reproduzia o erro antes da correção. Conferido no celular do Paulo (moto g56 5G, Android 16) com um APK release instalado por cima pelo adb: 8 trocas, 5 delas seguidas, sem falha. **O APK 0.2.0 distribuído tem o erro; o 0.3.0 não.**
- Segunda leva de endurecimento (em produção desde 2026-12-07; os testes do servidor e do app passam com ela, mas ela não tem testes próprios no servidor):
  - Servidor: "salas" de memória para trabalho pesado (`Memory.room`: imagem/importação e voz), no máximo 2 áudios no transcritor, 16 envios com corpo ao mesmo tempo (4 por usuário), 1 importação sendo lida e 2 sendo resumidas, até 100 mil mensagens por importação; o espaço em disco é reservado por envio; o transcritor tem limite de 90 s e uma resposta cortada vira erro, sem cobrança; erros internos de um `act` e do admin respondem um texto genérico e vão para o log.
  - Web (`web/src/main.ts`, com o `web/app.js` gerado): a página só explica o acesso por código; imagens são reduzidas para 2048 px antes do envio, até 20 por mensagem.
  - Android: até 20 imagens por mensagem; GIF acima dos limites do servidor vai como primeiro quadro; a cópia crua de uma imagem nunca sobra no cache; build release só aceita servidor `https://` e, sem `-PelumemServer`, aponta para a produção.
  - Deploy: o `install.sh` guarda a unit anterior como `elumem.service.prev` e completa um `/etc/elumem.env` antigo com `UNII_IP_HEADER`.
- **Pendências:**
  - Firebase: configurado pelo Paulo em 2026-12-07 (projeto `elumem-345ea`, admin → Push mostra "Ativo"). Falta ver um push chegar num celular; nenhum aparelho estava registrado até então.
  - Backup para fora da VM: instalado em 2026-12-07. Falta conferir no painel (Visão geral → Backup) que o timer rodou sozinho, e testar um restauro a cada três meses.
  - Definir no admin um **limite mensal padrão** e um teto de gasto no painel do provedor da chave. Hoje o padrão é ilimitado.
  - Rodar `bun smoke.ts` com chaves reais.
  - Bloquear um usuário não encerra as sessões dele. Para cortar o acesso, use "Encerrar sessões".
- Commit e push só quando o Paulo pedir.
