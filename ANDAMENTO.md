# Andamento em 2026-12-06 (para quem fizer o pull)

Este arquivo é a passagem de bastão de uma sessão longa. O `CLAUDE.md` continua sendo a referência do projeto; aqui fica só o que foi feito nesta leva, o que não foi verificado e o que falta. Responda ao Paulo em português do Brasil.

## Publicado em 2026-12-08

Tudo desta atualização (as duas seções abaixo) está no commit `1d64d9e` e em produção:

- **Servidor:** o binário desse commit roda na VM desde as 05:40 de Brasília (sha `42e1de29…`), sem reinícios nem erros no log. `/privacidade` responde 200 pelo endereço público. O anterior (`521bb4d`) ficou como `*.prev`, e há uma cópia do banco de antes em `/var/lib/elumem/backup/cloud-antes-2026-12-08.db`.
- **Backup:** o timer rodou sozinho pela primeira vez às 05:31 de 2026-12-08 (`ok`). O `backup.sh` novo foi instalado, e o `restic rewrite` tirou as 2 cópias `cloud-antes-*` do snapshot de 2026-12-07; `restic find` não acha mais nenhuma, nem `heard.json`.
- **Play:** o Paulo enviou o AAB 0.6.0 (versionCode 7) ao teste interno, que aparece como "Disponível para testadores internos" (nome temporário "com.paulo.elumem (unreviewed)" até a ficha ser revisada).
- **Falta:**
  - pôr testadores (aba "Testadores") e abrir o link de participação no celular;
  - colar a URL real do Croc no painel;
  - ver no celular a linha "Lembretes no minuto certo", o onboarding, o streaming e uma página com JavaScript.

## Atualização em 2026-12-08: páginas com JavaScript, streaming em ritmo de leitura, onboarding

Pedido do Paulo antes de preparar o AAB para a Play Store (teste interno). Publicado no mesmo dia (seção acima).

- **Páginas com JavaScript.**
  - Causa: o Rocket Loader do Cloudflare, ligado na zona `automamkt.com` (compartilhada com a Trama, então não foi mexido), reescreve os `<script>` de todo HTML.
  - O app agora pede a página como JSON (`Accept: application/json`), que o Cloudflare não toca.
  - O servidor insere um `SHIM` (armazenamento em memória, `crypto.randomUUID`), e o CSP ganhou `'unsafe-eval'` e `allow-forms` (com `form-action 'none'`).
  - Ao gravar, o modelo é avisado do que com certeza quebra a página (`Pages.problems`), para reescrever uma vez.
  - **Falha de segurança achada e fechada na revisão:** a primeira versão lia os scripts com `Bun.Transpiler`, cujas macros rodam código no servidor. Agora o script só é compilado com `new Function`, nunca chamado, e um teste prova que a macro não roda.
- **Streaming.**
  - Já estava ligado de ponta a ponta. O problema era o Haiku escrever mais rápido do que se lê.
  - `ui/screens/Pace.kt` revela a resposta a 90 caracteres por segundo, mais rápido quando atrasa, com no máximo 1 s de atraso, palavra a palavra, sem marcador markdown cru.
  - A mensagem gravada continua de onde a linha ao vivo estava.
- **Onboarding.**
  - Spec: `IntroScreen.kt` "Os anéis se apresentam". Servidor: `Access.fresh`, `hello.md` curto e `Chat.first`. App: `IntroScreen.kt`, `Stage.kt`, `ElumemRoot.kt`, `Session.kt`.
  - Detalhes no `CLAUDE.md` (Android: "Onboarding"). As capturas `B-/N-Boas-vindas-*` e `B-Conversa-primeira` foram vistas.
  - Contas que já escreveram (a do Paulo) não veem o onboarding. Para ver, é preciso uma conta nova.
- **Verificado:**
  - servidor no Linux: 198 de 198 (o teste de tempo do `Screen.test.ts` às vezes passa de 500 ms quando roda junto com o Gradle e passa sozinho);
  - app: 314 testes, lint sem erros;
  - o build `trial` (R8) compila;
  - duas rodadas de revisão independente (3 + 3 revisores), com os achados reais corrigidos e testados.
- **Não verificado, e vale ver no celular antes do AAB:**
  - uma página de verdade com JavaScript no WebView, passando pelo Cloudflare de produção;
  - o ritmo do streaming com o Haiku;
  - o onboarding inteiro: a fluidez das animações no moto g56, a marca pousando na barra, o microfone pedindo permissão ao escolher "falar";
  - o build minificado com a rota JSON das páginas.

### Mesmo dia, depois: dados do sistema do admin, e o app pronto para a Play Store

- **Dados ao vivo do sistema do admin (`Source.ts`).**
  - Pedido do Paulo: enriquecer um usuário com uma URL de dados do sistema dele. O exemplo era a Rede Croc, uma URL com `?secret=` que devolve uns 32 KB de JSON: vendas por período, 18 lojas, territórios.
  - No painel: cartão "Dados ao vivo do seu sistema", com Salvar, Testar e Remover. O endereço é sempre mascarado.
  - No modelo: uma linha por turno e a ferramenta `source`, que busca quando a conversa toca no negócio.
  - Detalhes no `CLAUDE.md`.
  - Revisão independente: 7 achados, todos corrigidos e testados. Entre eles:
    - o segredo ecoado na resposta;
    - a busca do endereço antigo servindo para o novo;
    - um JSON muito aninhado travando o servidor.
  - A resposta real do Croc, convertida no Linux: 32,7 KB de JSON viram 18,8 KB de texto (uns 5 mil tokens), sem corte, em 13 ms.
  - O segredo real chegou a ser escrito num teste. Foi trocado por um valor falso antes de qualquer commit; nenhum arquivo do repositório tem o segredo nem os dados pessoais da resposta real.
  - **Falta:** colar a URL real no painel de produção depois de publicar e ver um modelo de verdade usar a ferramenta. O endereço de produção do Croc não é o `croc-lojas.test` do exemplo.
- **Play Store** (pesquisa nas páginas oficiais em 2026-12-08; passo a passo em `android/PLAY.md`):
  - `USE_EXACT_ALARM` saiu, porque travaria até o teste interno. Ficou `SCHEDULE_EXACT_ALARM`, rearmada quando a pessoa dá a permissão.
  - O aviso do WhatsApp agora diz para onde as mensagens vão e quem as lê.
  - A política de privacidade fica em `/privacidade`, com link em Ajustes.
  - O bloqueio do APK pelo WhatsApp foi o Play Protect, e não a verificação de desenvolvedor.
  - **Decisão do Paulo pendente:** a chave de assinatura no Play. A recomendação é enviar a nossa: o app instalado pelo cabo atualiza sem desinstalar.
- **Duas rodadas de conferência independente** compararam a política e o aviso com o código e revisaram as mudanças. Corrigido no código:
  - os 3 dias do WhatsApp agora valem para todos, com ou sem noite, pela varredura `Heard.start` a cada 15 minutos;
  - "Sair" pede ao servidor que esqueça a cidade, a agenda e o WhatsApp, em paralelo e antes do logout, que tem prazo próprio;
  - o backup não leva `heard.json` nem as cópias `cloud-antes-*`, que agora somem em 30 dias, e a limpeza das cópias vencidas é completa (`--max-unused 0`);
  - a linha "Lembretes no minuto certo" aparece em Ajustes enquanto o Android nega o alarme exato. Isso acontece em todo Android 14 ou mais novo, inclusive ao atualizar do 0.5.1.
- Também corrigido, no texto da política:
  - a localização passa pelo serviço de localização do Google para virar nome de cidade;
  - o número de quem não está nos contatos vai como nome;
  - o push leva o começo da mensagem;
  - foi incluída a busca na web;
  - ficou dito o que sobra depois de apagar.
- **Ao publicar, nesta ordem:**
  1. O servidor, que traz `/privacidade`, a URL de dados e a varredura do WhatsApp.
  2. O `backup.sh` novo, pelo `backup-install.sh`, que pode rodar de novo sem risco.
  3. Uma vez, o `restic rewrite` do `deploy/README.md`, que tira `heard.json` e `cloud-antes-*` das cópias antigas.
  4. Abrir `https://elumem.automamkt.com/privacidade` numa janela anônima.
  5. Só então enviar o AAB ao Play.
- **Verificado:** servidor 213 de 213 no Linux; app 315 testes, lint sem erros. O AAB foi refeito do zero (`clean bundleRelease`): sem `USE_EXACT_ALARM`, assinado com a nossa chave (CN=Elumem), 7,1 MB.
- **Não verificado:** a linha "Lembretes no minuto certo" e a tela "Alarmes e lembretes" num celular de verdade (`adb shell appops get com.paulo.elumem SCHEDULE_EXACT_ALARM` depois de instalar).

## Atualização em 2026-12-07 (sessão seguinte, na máquina com Android Studio)

Esta seção vale mais que o resto do arquivo onde os dois divergirem.

- **Pull feito.** A pasta desta máquina tinha uma segunda leva de endurecimento sem commit (descrita no `CLAUDE.md`, em "Segunda leva de endurecimento"). Ela foi reaplicada por cima do pull sem conflito e entrou no commit `d8963a3`, junto com as correções abaixo.
- **O app compilou de primeira** e os testes passaram: `./gradlew testDebugUnitTest lintDebug` dá 185 testes, 0 falhas, lint com 0 erros (o `ScheduleExactAlarm` não aparece). As dúvidas da revisão sobre o `Dialog` no Robolectric e a contagem de alarmes não se confirmaram.
- **Achados da revisão do Kotlin:** corrigidos os de número 1, 2, 3, 4 e 6, com testes novos em `RemindersTest.kt`. O 5 espera a decisão do Paulo e o 7 ficou como está. Detalhes na seção dos achados.
- **Suíte do servidor:** o Ubuntu do WSL não subiu nesta máquina (`HCS_E_CONNECTION_TIMEOUT`, três tentativas; o `wsl --shutdown` não foi usado porque derrubaria os contêineres `redis` e `mysql` do Docker Desktop). A suíte rodou no Windows: 144 passam e 5 falham, todas da lista já conhecida do Windows (as 3 de `/tmp` do `Cloud.test.ts`, "an act's body is capped by its kind" e "a turn's wait names the model it runs on"). **Falta a confirmação no Linux.**
- **Suíte no Linux, depois:** o WSL voltou mais tarde na mesma sessão. `bun test --isolate` dá 148 de 148, três vezes seguidas. A primeira rodada depois do `rsync` teve uma falha sem nome que não se repetiu e cujo log não foi guardado.
- **Publicado em 2026-12-07, a pedido do Paulo:**
  - commits `d8963a3`, `1bc5a97` (regera o `web/app.js`, que estava atrás do `web/src/main.ts`) e `b0009a2`, já no `origin/main`;
  - servidor em produção com esses commits: cópia do banco antes (`/var/lib/elumem/backup/cloud-antes-2026-12-07.db`), `install.sh`, serviço ativo, `/api/reminders` responde 401 sem sessão e `/api/login` responde 404, por dentro e pelo endereço público; a Trama seguiu ativa;
  - APK release 0.2.0 (versionCode 2) em `android/app/build/outputs/apk/release/app-release.apk`, assinado com a chave de sempre.
- **Firebase configurado pelo Paulo** em 2026-12-07: projeto `elumem-345ea`, admin → Push "Ativo", nenhum aparelho registrado ainda. O Paulo ia instalar o APK 0.2.0 e testar push e lembrete; o resultado não chegou a esta sessão.
- **Fase 3 (páginas HTML) escrita e testada; publicada em 2026-12-07 (commit `6b32fd2`).** O Paulo confirmou a exceção do WebView ("centralizamos a webview apenas para essas demos interativas isolada"), e ela está registrada no `CLAUDE.md`.
  - Servidor: `Pages.ts` (arquivos em `users/<id>/pages`, limites, CSP, rotas `/api/pages*`), ferramentas `page` e `pages` em `Skills.ts`, encaixe em `Elumem.ts`, seção "Pages" no `prompt.txt`, `Pages.test.ts`. O `Hardening.test.ts` passou a esperar o servidor escutar antes de pedir o código: era essa a falha sem nome da suíte.
  - Android: `ui/screens/PageScreen.kt` (o único WebView, trancado), `ui/screens/PagesScreen.kt` (lista, por Ajustes), cartão no chat (`ChatUi.kt`, `ChatRows.kt`), `Api.pages`, `Api.page`, `Api.pageDelete`, rotas em `ElumemRoot.kt`, `pages_strings.xml`, `PagesTest.kt`. Capturas em `android/app/build/shots/`: `page-card.png`, `pages.png`, `pages-empty.png`.
  - Verificado: suíte do servidor no Linux, 153 de 153; app, 194 testes e lint sem erros; prova num servidor real (WSL) com sessão de verdade: lista, documento servido com o CSP, 401 sem sessão, 404 para página inexistente e para caminho com `..`, 403 de outra origem, apagar.
  - Não verificado: nada num celular (o WebView do Robolectric não renderiza, então a página aberta nunca foi vista); nada com um modelo de verdade (se ele usa `page` na hora certa e quanto gasta por página; o limite é 100 KB). O cliente web não mostra as páginas.
- **Travamento da lâmpada: achado e corrigido (commit `6b32fd2`, APK 0.3.0).** O Paulo instalou o APK 0.2.0 e o app fechava ao trocar o tema. Com o celular no adb (`adb logcat -b crash`), o erro era `StackOverflowError` em `CanvasDrawScope.getDensity`, vindo de `ThemeReveal.kt`: um `2.dp.toPx()` dentro de `layer.record { }`. Correção: a borda do círculo é medida na composição e passada em px. O `RevealTest.kt` ganhou um teste que entrega um quadro congelado ao `ThemeRevealHost` (`capture`), falhava com o mesmo erro antes da correção e passa depois. App: 196 testes, lint sem erros. No celular (moto g56 5G, Android 16), APK release instalado por cima: 8 trocas de tema, o círculo visto no meio, mesmo processo, nenhuma falha nova. O APK 0.2.0 tem o erro; o 0.3.0 não.
- **Nota do admin por usuário, escrita e testada; publicada em 2026-12-07 (commit `6b32fd2`)** (pedido do Paulo em 2026-12-07): `Brief.ts`, rota `POST /api/admin/users/<id>/brief`, cartão no `web/admin.html`, encaixe em `Chat.context` (`Server.ts`). Suíte no Linux: 154 de 154. Cartão visto no painel com `?mock=1`.
- **Dados de fora (rede Croc), só conversado:** o Paulo quer que um usuário que é cliente dele (rede Croc, lojas) tenha no Elumem os dados das lojas. A recomendação dada foi uma rota privada no sistema do cliente, que o servidor do Elumem consulta com um token (URL e token por usuário no admin, resposta em texto curto, guardada por alguns minutos e mostrada junto com a nota do admin); MCP ficou descartado por ser complexo demais para isso. O Paulo disse que ia mandar o contexto do sistema; nada foi escrito.
- **Fase 4 (celular como sentidos) escrita e testada; publicada em 2026-12-07 (commit `6b32fd2`).**
  - Servidor: `Senses.ts` (`users/<id>/senses.json`, rota `POST /api/senses`), encaixe em `Chat.context` (`Server.ts`) e em `Elumem.ts`, seção "What you are told from outside" no `prompt.txt`, `Senses.test.ts`.
  - Android: `senses/Senses.kt` (escolhas, envio, job da agenda, leitura da cidade e da agenda), `Api.senses`, chaves "Onde estou" e "Minha agenda" em Ajustes (`SettingsSheet.kt`, `ElumemRoot.kt`), `senses_strings.xml`, permissões no manifesto, `SensesTest.kt`.
  - O build de debug passou a ser `com.paulo.elumem.dev` ("Elumem dev"), para conviver com o app de verdade no celular.
  - Verificado: suíte do servidor no Linux, 158 de 158; app, 206 testes e lint sem erros; no celular do Paulo, build de debug com servidor local (`adb reverse tcp:8788 tcp:8788`): entrar com código, o grupo novo em Ajustes, o pedido de localização aproximada do Android ao ligar "Onde estou" e, com as duas permissões dadas pelo Paulo, a cidade (cidade, estado e país, sem coordenadas) e a agenda (título, horário, local) chegando ao `senses.json` do servidor.
  - Não verificado: nada com um modelo de verdade; o envio da agenda com o app fechado (job de 12 h); uma mudança de cidade.
  - O "Elumem dev" ficou instalado no celular do Paulo, com sessão num servidor local que só existe com o PC ligado. Pode ser desinstalado sem afetar o app de verdade.
- **Fase 5 (celular como mãos) escrita e testada; publicada em 2026-12-07 (commit `6b32fd2`).**
  - Servidor: `Hands.ts` (fila em `users/<id>/hands.json`, rotas `GET /api/hands` e `POST /api/hands/done`), ferramentas `event` e `alarm` em `Skills.ts`, push `hands` em `Push.ts`, encaixe em `Chat.context` e em `Elumem.ts`, seção "What the phone does for you" no `prompt.txt`, `Hands.test.ts`.
  - Android: `hands/Hands.kt` (busca a fila, grava na agenda, pede o alarme ao relógio, guarda o resultado até o servidor ouvir), `Api.hands` e `Api.handDone`, pedido de permissão da agenda em `ElumemRoot.kt`, push em `ElumemMessagingService.kt`, rótulos em `hands_strings.xml`, permissões `WRITE_CALENDAR` e `SET_ALARM`, `HandsTest.kt`.
  - Verificado: suíte do servidor no Linux, 165 de 165; app, 217 testes e lint sem erros; prova num servidor de verdade no Linux com sessão: fila vazia, dois pedidos entregues, respostas aceitas, pedido desconhecido recusado (400), 401 sem sessão, e o texto que o turno seguinte lê. Os binários (`deploy/vm/build.sh`) compilam com tudo isto.
  - No celular, com autorização do Paulo ("Sim, pode testar"), build de debug e servidor local, pedidos postos direto na fila (sem modelo):
    - o compromisso "Teste do Elumem (pode apagar)", em 2026-12-08 às 15:00, foi gravado na agenda dele e lido de volta pelo próprio app (`senses.json`);
    - a permissão de gravar veio sem diálogo, porque a de ler já estava dada (mesmo grupo no Android);
    - **defeito achado e corrigido:** o aparelho tem dois apps de relógio (Google e AMdroid), então o Android abriu a tela "abrir com", nenhum alarme foi criado e o app disse "feito". Agora o app de relógio é chamado pelo nome: o do próximo alarme a tocar, senão o do aparelho (`PhoneClock.pick`, teste novo no `HandsTest.kt`). Repetido no celular: o AMdroid criou o alarme das 15:00 e mostrou o aviso dele por cima do chat. App: 218 testes, lint sem erros;
    - sobrou no aparelho: o compromisso de teste, o alarme de teste no AMdroid e o "Elumem dev".
  - Não verificado: nada com um modelo de verdade (a espera de 6 s da ferramenta); o diálogo de permissão num aparelho que nunca deu a agenda; o push `hands` com o app fechado; um aparelho sem nenhum alarme marcado e com dois relógios (cai no relógio de fábrica).
  - Fora desta fase: cerca geográfica; alterar ou apagar o que já foi criado no celular.
- **Fase 6 (backup para fora da VM) escrita, no git (commit `6b32fd2`) e instalada na VM em 2026-12-07 (ver abaixo).** `deploy/vm/backup.sh`, `elumem-backup.service`, `elumem-backup.timer`, `backup-install.sh`, seção nova no `deploy/README.md`, e o estado do último backup na Visão geral do painel (`Admin.ts`, `web/admin.html`, teste no `Admin.test.ts`). Testado no WSL com um restic simulado antes de ir para a VM.
- **Publicado em 2026-12-07 pela segunda vez no dia, a pedido do Paulo ("Sim, publique"):**
  - commit `6b32fd2` no `origin/main`: fases 3 a 6, nota do admin, correção da lâmpada e app 0.3.0;
  - servidor em produção com esse commit: cópia do banco antes (`/var/lib/elumem/backup/cloud-antes-2026-12-07-b.db`), `install.sh`, serviço ativo e sem erros no log; `/api/hands`, `/api/senses`, `/api/pages` e `/api/reminders` respondem 401 sem sessão e `/api/login` responde 404, por dentro e pelo endereço público; a Trama seguiu ativa; o servidor anterior (`1bc5a97`) ficou como `*.prev`;
  - APK release 0.3.0 (versionCode 3) em `android/app/build/outputs/apk/release/app-release.apk`, assinado com a chave de sempre (certificado `CN=Elumem, O=Paulo, C=BR`). **Não instalado em nenhum celular**: o do Paulo não estava no cabo;
  - o backup para fora da VM não foi instalado nessa hora (faltavam o bucket, o token e o restic na VM).
- **Backup instalado na VM em 2026-12-07**, depois de o Paulo criar o bucket R2 `elumem-backup`, o token só dele e o arquivo `~/.elumem-keys/elumem-backup.env` no PC:
  - `apt-get install restic` (0.16.4, só esse pacote, com `NEEDRESTART_SUSPEND=1` para o apt não reiniciar serviço nenhum; a Trama e o cloudflared seguiram ativos);
  - o arquivo de segredos foi pelo stdin do ssh para `/etc/elumem-backup.env` (root 600) e o `backup-install.sh` criou o repositório, ligou o timer e fez a primeira cópia;
  - conferido: `backup/last.json` com `ok: true`; snapshot com 48 arquivos (660 KB), a cópia do banco e os chats, sem o banco vivo nem `recall.db`; restauro de prova do banco numa pasta de rascunho, idêntico ao original, e a pasta apagada;
  - não visto: o timer disparando sozinho (próxima vez em 2026-12-08, 05:30 de Brasília), o `restic check` de domingo e o cartão "Backup" do painel com o dado de verdade;
  - a senha do repositório tem 11 caracteres. É do Paulo decidir se troca (`restic key passwd`, sem refazer o backup).
- **Sugestões de lembrete, compromisso e alarme, escritas e testadas em 2026-12-07; publicadas no mesmo dia (commit `b090921`, ver abaixo).** Pedido do Paulo: nada pode depender de o usuário configurar coisas, e mais importante que guardar lugares é perceber o que ele diz que precisa sem dar hora ("preciso comprar ração", "tenho que devolver o livro da Ana") e transformar isso em sugestão de agendamento. A cerca geográfica ficou para depois, como mais um gatilho.
  - Servidor: `Offer.ts` (tabelas `offers` e `offer_apps`, rotas `/api/offers*`, relógio que envia as sugestões da noite às 9h), ferramenta `offer` em `Skills.ts` (também da reflexão noturna), push `offer` em `Push.ts`, encaixe em `Chat.context` e `Chat.call` (`Server.ts`) e em `Elumem.ts`, seção "Offers" no `prompt.txt`, passo 6 no `night.txt`, `Offer.test.ts`.
  - Android: `offers/Offers.kt` (lista, toque, recusa guardada até o servidor ouvir, notificação), `offers/OfferReceiver.kt`, `ui/screens/OfferCards.kt` (cartões acima do campo de texto), `Notifications.showOffer`, `Api.offers`, `Api.offerTake`, `Api.offerRefuse`, encaixes em `ElumemRoot.kt`, `ConversationScreen.kt`, `MainActivity.kt`, `ElumemApp.kt`, `Session.kt` e `ElumemMessagingService.kt`, `offers_strings.xml`, o receptor no manifesto, `OffersTest.kt`, `OffersShotTest.kt`. Versão 0.4.0 (versionCode 4) no `build.gradle.kts`.
  - Verificado: suíte do servidor no Linux, 175 de 175; app, 237 testes e lint sem erros; capturas `B-Conversa-sugestoes.png` e `N-Conversa-sugestoes.png` em `android/app/build/shots/`; prova num servidor de verdade no Linux com sessão: lista vazia, duas sugestões listadas, a terceira barrada pelo freio de 2 abertas, toque que virou lembrete (`/api/reminders`), toque que virou pedido à agenda (`/api/hands`), segundo toque com 409, 401 sem sessão, nenhum erro no log.
  - Não verificado: nada num celular (o cartão, a notificação das 9h com botões, o toque no alarme abrindo o app); nada com um modelo de verdade (se ele oferece na hora certa, sem exagero, e se os horários fazem sentido; o custo a mais da reflexão noturna é pequeno, porque `offer` é só mais uma ferramenta dela).
  - **Publicado em 2026-12-07, a pedido do Paulo ("Sim, publique"):** commit `b090921` no `origin/main`; servidor em produção com esse commit: cópia do banco antes (`/var/lib/elumem/backup/cloud-antes-2026-12-07-c.db`), `install.sh`, serviço ativo e sem erros no log, tabelas `offers` e `offer_apps` criadas; `/api/offers`, `/api/offers/take`, `/api/hands`, `/api/reminders`, `/api/pages` e `/api/senses` respondem 401 sem sessão e `/api/login` responde 404, por dentro e pelo endereço público; a Trama e o cloudflared seguiram ativos; o servidor anterior (`6b32fd2`) ficou como `*.prev`. APK release 0.4.0 (versionCode 4) em `android/app/build/outputs/apk/release/app-release.apk`, assinado com a chave de sempre (certificado `CN=Elumem, O=Paulo, C=BR`). **Não instalado em nenhum celular.**
- **Custo conferido em 2026-12-07 (pergunta do Paulo: "achei bem elevado o gasto"), nada alterado:** o livro-caixa (`usage`) bate com o console da Anthropic (820.190 tokens de entrada contra 820.207) e os preços do `Price.ts` batem com a tabela. O cache funciona: dentro de 5 minutos um turno lê 14 a 18 mil tokens do cache. O gasto vem do Sonnet 5.5 e das retomadas "frias" (pausa maior que os 5 minutos do cache): 6 delas custaram US$ 0,24 dos US$ 0,47 do dia. O Paulo decidiu testar a conversa no Haiku 5.5 por uns dias. Não feito: cache de 1 hora no prompt fixo (só compensa com mais gente usando) e enxugar o prompt fixo (uns 11 mil tokens).
- **Conversas do WhatsApp, escritas e testadas em 2026-12-07; publicadas no mesmo dia (commit `521bb4d`, ver abaixo).** Pedido do Paulo: acompanhar o WhatsApp como mais uma forma de o Elumem saber da vida do usuário, sem deixar o banco crescer: só para a reflexão noturna, e o que fica de palpável é a sugestão e o "evento memorável".
  - Servidor: `Heard.ts` (`users/<id>/heard.json`, no máximo 300 mensagens e 3 dias, rota `POST /api/heard`), encaixe em `Elumem.ts`, em `Chat.context(chat, night)` e em `Chat.night` (`Server.ts`: a noite lê, e apaga o que leu se terminou bem; roda só pelo que foi ouvido enquanto o usuário escreveu nos últimos 7 dias), o gancho `context(night)` em `Tools.ts`, passo 7 no `night.txt` (perfil, seção `marcos` para eventos memoráveis, pensamento marcado "(WhatsApp)", sugestões), um parágrafo no `prompt.txt` (dizer de onde soube), `marcos` na descrição da ferramenta `profile`, `Heard.test.ts`.
  - Android: `senses/Heard.kt` (o `HeardService`, a leitura da notificação, a fila, o envio em lotes, o job), uma chave só em Ajustes (`SettingsSheet.kt`), a explicação e a tela do Android em `ElumemRoot.kt`, `Api.heard`, encaixes em `ElumemApp.kt` e `Session.kt`, o serviço no manifesto, `heard_strings.xml`, `HeardTest.kt`, `HeardSettingsTest.kt`. Uma primeira versão tinha uma lista para escolher conversas (grupos desligados por padrão); o Paulo mandou tirar ("tudo que exige do usuário é irrelevante"): agora toda conversa que notifica é acompanhada, e quando há mensagens demais as de grupo cedem antes das escritas só para o usuário.
  - Verificado: suíte do servidor no Linux, 180 de 181 (a que falha é um teste de tempo do upstream, "a pasted box in the history keeps each key fast" em `Screen.test.ts`, limite de 500 ms: nesta máquina oscilou entre 425 e 570 ms também no código do commit `9575011`, sem relação com esta mudança); app, 249 testes e lint sem erros; prova num servidor de verdade no Linux com sessão: 401 sem sessão, envio aceito, o mesmo envio de novo sem duplicar, pedido ruim com 400, desligar apagando o arquivo, nenhum erro no log.
  - **Visto no celular do Paulo em 2026-12-07** (build de debug `com.paulo.elumem.dev` pelo cabo, servidor local na porta 8788, sem mudar o código): a chave em Ajustes, a explicação, e "Continuar" abrindo direto a tela "acesso a notificações" do Elumem dev (o Paulo ligou; instalada pelo adb, a chave do Android não veio como "configuração restrita"). 4 mensagens de verdade de uma conversa de pessoa foram lidas das notificações, cada uma uma vez, enviadas quando o app voltou para a frente, e guardadas no `heard.json` em ordem e sem duplicata; a fila do celular esvaziou; para o servidor foram só nome, texto e hora (o identificador com o telefone ficou no aparelho); o `Heard.show` montou o bloco da noite como planejado. Uma notificação de grupo foi vista só pela estrutura (`dumpsys notification`): estilo de conversa, categoria `msg`, `conversationTitle`, marca de grupo, `shortcutId`, e o resumo com `GROUP_SUMMARY` que o app ignora.
  - **Ainda não verificado:** uma mensagem de grupo de ponta a ponta; a tela de "configurações restritas" num APK instalado por arquivo; o job de 15 minutos com o app fechado. E com um modelo de verdade, que é o que decide se a funcionalidade vale: o que a noite tira das mensagens (o que se espera de palpável são as **pendências**: o que pediram ao usuário vira sugestão de manhã), se ela respeita o "não copie", e quanto isso custa por noite.
  - **Só WhatsApp (Paulo, 2026-12-07):** ler avisos de banco, Pix e outros apps foi discutido e **descartado por ora**. O Paulo: "antes precisamos entender o que fazer com a informação", "talvez seja imprecisa, não tô vendo utilidade palpável". O teste para qualquer fonte nova: o que o usuário veria ou tocaria na manhã seguinte por causa dela. Não proponha de novo sem uma resposta a isso.
- **Pendências e resumo da manhã, escritos e testados em 2026-12-07; publicados no mesmo dia (commit `521bb4d`, ver abaixo).** O Paulo pediu ideias para melhorar o app, escolheu o resumo da manhã com as pendências, e corrigiu: "todos os dias acho demais", o servidor/IA tem que julgar se vale mandar, "se não tiver nada não mandar".
  - Servidor: `Todo.ts` (`users/<id>/todos.json`, até 30 abertas, ferramentas `todo` e `done`, rotas `GET /api/todos` e `POST /api/todos/done`), `Morning.ts` (tabela `mornings`, ferramenta `morning` só da noite, dita às 8h do usuário sem chamar a IA por `Chat.morning`; freios: uma por manhã, 4 por semana, nenhuma depois de 2 sem o usuário escrever; não enviada se ele escreve antes das 8h, e o turno é avisado), encaixes em `Skills.ts`, `Elumem.ts` e `Server.ts`, passos 8 (lista) e 9 (mensagem da manhã) no `night.txt`, seção "The pending list" e um parágrafo sobre a manhã no `prompt.txt`, `Todo.test.ts`, `Morning.test.ts`, e as listas de ferramentas em `Night.test.ts`, `Recall.test.ts`, `Remind.test.ts`, `Heard.test.ts` e `Elumem.test.ts`.
  - Android: `ui/screens/TodosScreen.kt`, `todos_strings.xml`, `Todo`/`TodoList` em `Models.kt`, `Api.todos` e `Api.todoDone`, a rota e a linha de Ajustes em `ElumemRoot.kt` e `SettingsSheet.kt`, rótulos em `ChatTexts.kt` e `ChatRows.kt`, `TodosTest.kt`. A mensagem da manhã não tem código no app: chega como mensagem comum.
  - Verificado: suíte do servidor no Linux, 194 de 194; app, 256 testes e lint sem erros; capturas `B-Pendencias.png` e `B-Pendencias-vazia.png` em `android/app/build/shots/`; prova num servidor de verdade no Linux com sessão: 401 sem sessão, lista vazia, dois itens listados, um marcado, 409 ao marcar de novo e para um id desconhecido, quem marcou gravado como `user`, tabela `mornings` com índices e gatilho criados, nenhum erro no log.
  - **Não verificado, e é o que decide se isto presta:** nada com um modelo de verdade. Se o modelo anota pendências na medida certa e as tira quando deve; se a noite julga bem quando vale a mensagem da manhã (a maioria das noites deve dar nenhuma) e o que escreve; quanto os passos 8 e 9 somam ao custo da noite. Também nada num celular: a tela "Pendências" e a mensagem chegando às 8h. A entrega em si (`Chat.morning`) só foi exercida no teste, com a IA simulada.
  - Decisões tomadas sem perguntar, fáceis de mudar (constantes no topo de `Morning.ts` e `Todo.ts`): 8h como hora da mensagem; 4 por semana; 2 sem resposta para parar; "resposta" é o usuário escrever qualquer coisa depois; 30 pendências abertas; marcar como feita não pede confirmação.
- **Publicado em 2026-12-07, a pedido do Paulo ("Sim, publique"): WhatsApp, pendências e resumo da manhã.** Commit `521bb4d` no `origin/main`, com a versão do app em 0.5.0 (versionCode 5).
  - Servidor em produção com esse commit: cópia do banco antes (`/var/lib/elumem/backup/cloud-antes-2026-12-07-d.db`), `install.sh`, serviço ativo, sem reinícios e sem erros no log; tabela `mornings` com os dois índices e o gatilho criados; `/api/todos`, `/api/todos/done` e `/api/heard` respondem 401 sem sessão, por dentro e pelo endereço público (`/api/offers` e `/api/reminders` também, por dentro); `/api/app` responde 200; a Trama e o cloudflared seguiram ativos; o servidor anterior (`b090921`) ficou como `*.prev`.
  - APK release 0.5.0 (versionCode 5), assinado com a chave de sempre (certificado `CN=Elumem, O=Paulo, C=BR`). **Não instalado em nenhum celular**, e substituído no mesmo dia pelo 0.5.1 minificado (ver abaixo).
  - Em produção a reflexão noturna já tem os passos 7, 8 e 9: a partir da noite seguinte ela pode anotar pendências e deixar a mensagem da manhã para quem escreveu no dia, mesmo com um app antigo. As mensagens do WhatsApp só chegam de um celular com o 0.5.0 e a chave ligada.
  - No celular do Paulo ficou o "Elumem dev" (debug 0.4.0) com acesso a notificações ligado e apontado para um servidor local de teste: desligar a chave nele, ou desinstalar, quando o 0.5.0 de verdade estiver instalado.
- **R8 ligado no build release em 2026-12-07 (pedido do Paulo: "Sim, ligue o R8"); app 0.5.1 (versionCode 6). Commit `eb7569a` no `origin/main`.** O Paulo perguntou se o APK estava otimizado para passar aos amigos: era universal e assinado, mas sem minificação (35 MB).
  - `android/app/build.gradle.kts`: `isMinifyEnabled`, `isShrinkResources` e `proguard-rules.pro` no release; um build `trial` (o release minificado no lugar do "Elumem dev", com a chave de debug e http liberado) para provar o R8 num celular sem tocar no app de verdade. `android/app/proguard-rules.pro` só tem `-dontobfuscate` e os números de linha: as bibliotecas trazem as regras delas e o app não usa reflexão.
  - Verificado: o R8 compilou sem nenhuma regra a mais; 256 testes e lint sem erros (rodam no debug, não provam o R8); APK release 0.5.1 com 5,7 MB, as quatro arquiteturas, certificado `CN=Elumem, O=Paulo, C=BR`, apontando para a produção. No celular do Paulo, o `trial` instalado por cima do "Elumem dev" com um servidor local: a sessão antiga caiu na tela de código, entrou com um código novo, chat, lâmpada, Ajustes (mostra "Elumem 0.5.1"), Pendências (dois itens, um marcado, gravado no servidor como `user`), Lembretes, Páginas vazia, uma mensagem enviada (o servidor de teste respondeu "no API key", como esperado), 0 linhas no log de travamento.
  - Não verificado no build minificado: push, voz, página no WebView, `HeardService`, jobs do WorkManager, sentidos, mãos, sugestões. E o APK release de verdade continua sem ter sido instalado em nenhum celular.
  - Durante a prova, dois toques às cegas pelo adb caíram fora do app (o "voltar" saiu do Elumem e um toque acertou a lista de conversas do WhatsApp do Paulo; a tela lida em seguida ainda era a lista). Ao automatizar toques, confira antes de cada um que o app certo está na frente.
  - O "Elumem dev" que ficou no celular é esse `trial`, apontado para um servidor local que já foi desligado, e ainda com o acesso a notificações ligado.
- **O Play Protect recusou o APK 0.5.1 aberto pelo WhatsApp (2026-12-07, celular do Paulo).** A tela só diz "o app não foi instalado". No log do aparelho: o verificador da Play Store analisou o arquivo e a sessão caiu com `INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed`. Não era assinatura nem versão: o Paulo já tinha desinstalado o app de verdade e o "Elumem dev".
  - Pelo cabo (`adb install`) o mesmo APK instalou e abriu na tela de código, sem travar. O app de verdade no celular dele agora é o release 0.5.1 minificado; como ele desinstalou antes, precisa de um código novo para entrar.
  - **Há duas barreiras no Brasil, e o log não diz qual das duas agiu** (pesquisado em 2026-12-07; quem recusou foi o verificador da Play Store, que abriu um diálogo do Play Protect):
    1. Verificação de desenvolvedor do Android, em vigor no Brasil desde 30/09/2026: um pacote não registrado por um desenvolvedor verificado não instala em aparelho certificado, salvo pelo adb ou pelo "fluxo avançado" do próprio usuário (com espera de 24 h). O `com.paulo.elumem` não está registrado. Existe uma conta gratuita de "distribuição limitada" no Android Developer Console (sem documento, até 20 aparelhos, cada um autorizado por QR code ou link).
    2. Proteção contra fraude do Play Protect: bloqueia APK vindo de mensageiro, navegador ou gerenciador de arquivos que peça SMS, acesso a notificações ou acessibilidade. O 0.5.x declara o `HeardService`. Não achei fonte dizendo se um desenvolvedor registrado escapa dessa.
  - **O Paulo decidiu (2026-12-07): a leitura das notificações é o centro do app e não sai** ("não adianta tirar"). Não proponha um APK sem ela.
  - **Caminhos que mantêm a leitura:** Play Store em teste interno (até 100 pessoas por e-mail, instalação por link, atualização automática; conta de US$ 25 com verificação de identidade; passa pelas duas barreiras); registro de distribuição limitada (grátis, resolve a barreira 1, a 2 é incerta); cabo (`adb install`), aparelho por aparelho. Não peça a ninguém para desligar o Play Protect.
- **Próximo passo:** instalar o 0.5.1 no celular do Paulo (`adb install -r`, por cima do app de verdade), ligar "Conversas do WhatsApp" e ler as primeiras noites em `users/<id>/docs/agent/`: o que a noite tira das mensagens, se anota pendências na medida certa e quando decide mandar a mensagem da manhã. E ver com um modelo de verdade o que nunca foi visto: uma sugestão oferecida na conversa e o toque nela, a notificação das 9h, uma página aberta no WebView, a cidade e a agenda no início do turno, `event` e `alarm` (a espera de 6 s), um push chegando. Depois, as perguntas em aberto. O trabalho de tema entrou no APK como veio; o Paulo ainda não disse se está pronto.

## Resumo em três linhas

- Em 2026-12-06 nada disto estava em produção; foi publicado em 2026-12-07 (ver a atualização acima).
- O lado do servidor foi testado e provado num servidor real com o provedor de IA e o FCM simulados.
- O lado Android foi escrito sem compilar, na máquina anterior. Em 2026-12-07 ele compilou e passou nos testes (ver a atualização acima); ainda não foi visto num celular.

## O plano combinado com o Paulo

O Paulo aprovou este plano, nesta ordem:

1. **Busca na memória** (só servidor). Feito.
2. **Lembretes confiáveis** (servidor + Android). Servidor feito e provado; Android escrito sem compilar.
3. **Páginas HTML**: uma ferramenta `page(nome, título, html)` para o Elumem escrever resumos bonitos e o app mostrar. Escrito e testado em 2026-12-07; servidor em produção, app no APK 0.3.0, nunca visto num celular.
4. **Celular como sentidos**: o app informa de tempos em tempos a cidade e a agenda, e isso aparece no contexto do turno (`Chat.context`). Escrito e testado em 2026-12-07; servidor em produção, app no APK 0.3.0; visto no celular só com o build de debug.
5. **Celular como mãos**: criar evento na agenda, alarme; cerca geográfica depois. Evento e alarme escritos e testados em 2026-12-07; servidor em produção, app no APK 0.3.0; vistos no celular só com o build de debug, sem modelo.
6. **Backup para fora da VM**: script + timer em `deploy/vm/`. Escrito e instalado na VM em 2026-12-07; a primeira cópia foi conferida.

Antes disso, na mesma sessão, entraram perfil, relógio, lembretes, notas próprias (`self`), iniciativa própria e reflexão noturna. Tudo descrito no `CLAUDE.md`.

Decisões e restrições que o Paulo deu e que valem para as próximas fases:

- **Voz de resposta:** sem orçamento. Fica texto. Só entra se houver opção gratuita ou muito barata (o TextToSpeech do próprio Android é gratuito, mas a voz é robótica; ficou fora do plano).
- **HTML:** o objetivo não é construir sistemas nem landing pages, e sim resumos interativos e bonitos que o usuário vê no app.
- **Celular como dispositivo:** o Paulo gostou da ideia de o Elumem saber onde o usuário está e se está viajando, e tirar disso ideias próprias.
- Para o celular, **não** reaproveitar o mecanismo de "device" do upstream (ele supõe um terminal sempre conectado). O caminho é uma fila que o app esvazia.

## O que foi feito nesta leva

### Servidor

- `Recall.ts`: ferramentas `recall` e `day` (índice FTS5 por usuário em `users/<id>/recall.db`).
- `Night.ts` + `night.txt`: reflexão noturna.
- `Profile.ts`, `Clock.ts`, `Skills.ts`, `Remind.ts`: perfil, notas próprias, fuso, lembretes e iniciativa própria.
- **Entrega confirmada dos lembretes** (fase 2), em `Remind.ts`, `Push.ts` e `Server.ts`:
  - tabelas `firings` e `apps`;
  - reenvio do push sem confirmação (2, 10 e 30 min), só para usuários cujo app já pediu a lista;
  - rotas `GET /api/reminders`, `POST /api/reminders/seen`, `/snooze` e `/cancel`;
  - o push de lembrete leva `rid`, `due` e `fid`.
- Testes: `Remind.test.ts`, `Night.test.ts`, `Recall.test.ts`, e ajustes em `Elumem.test.ts`.

### Android

- Rótulos das ferramentas novas no chat, canal "Lembretes", envio do fuso em `/ws?tz=`.
- **Lembretes no celular** (fase 2):
  - `push/Reminders.kt`: lista guardada, alarmes locais, uma notificação por lembrete, confirmação ao servidor, fila de confirmações sem rede (WorkManager).
  - `push/ReminderReceiver.kt`: alarme, botões "Feito" e "Adiar 1h", rearmar no boot.
  - `ui/screens/RemindersScreen.kt`: tela "Lembretes", aberta por Ajustes; lista e cancela.
  - Edições em `Notifications.kt`, `PushMessage.kt`, `ElumemMessagingService.kt`, `data/Api.kt`, `data/Models.kt`, `data/Session.kt`, `ElumemApp.kt`, `ui/ElumemRoot.kt`, `ui/screens/SettingsSheet.kt`, `AndroidManifest.xml`.
  - Testes novos: `push/RemindersTest.kt`, `ui/RemindersShotTest.kt`; ajustes em `data/TestEnv.kt` e `push/PushPayloadTest.kt`.
- **Trabalho de tema de outra sessão**, que estava na mesma pasta e entrou neste commit a pedido do Paulo ("commita tudo"): modo escuro/lâmpada (`ui/theme/LumenMode.kt`, `ThemeReveal.kt`, `Motion.kt`, `ui/components/Lamp.kt`), `ui/screens/ImageViewer.kt`, `ThemeTest.kt` e mudanças em vários arquivos de tela. Eu não escrevi nem revisei esse trabalho e não sei se ele estava terminado. Pergunte ao Paulo antes de mexer nele.

## O que foi verificado e o que não foi

Verificado:

- Os testes dos arquivos do Elumem no servidor passam (`Remind`, `Night`, `Recall`, `Elumem`, `Tools`, `Push`, `Hardening`).
- A suíte completa do servidor, **no Windows**, deixa só as falhas que já existiam antes: "a pasted box in the history keeps each key fast", "a turn's wait names the model it runs on, not one picked since", o erro de `/tmp` do `Cloud.test.ts`, e "an act's body is capped by its kind", que é instável (EPERM do Windows) e passa na repetição. No Linux (WSL) essas não deveriam aparecer: rode lá para confirmar.
- Servidor real com provedor e FCM simulados: a reflexão noturna, a busca na memória e a entrega confirmada (push 4 s depois da hora, reenvio aos 120 s, confirmar, adiar e cancelar por HTTP).
- O binário (`bun build --compile`) do servidor e do CLI compila.

Não verificado:

- **Nenhum código Android desta leva foi compilado.** Nem os testes novos do app foram rodados.
- Uma revisão independente do Kotlin dos lembretes (só leitura, sem compilar) terminou depois do commit `b6395e2`. Ela não achou nada que quebre a compilação ou os testes novos, mas achou falhas de lógica em casos de borda. **Nenhuma foi corrigida**: estão na seção "Achados da revisão do Kotlin", mais abaixo.
- Nada foi visto num celular de verdade: alarme com o app fechado, comportamento em Doze, botões da notificação, rearmar depois de reiniciar.
- Nada foi visto com um modelo de verdade: persona, entrevista do perfil, qualidade da reflexão noturna, uso de `recall`.
- O adiar por `{reminder, due}` (o que o app usa) tem teste unitário no servidor, mas não passou pela prova no servidor real.

## Próximos passos, em ordem

1. **Compilar e testar o app** (máquina com Android Studio):
   ```sh
   cd android && ./gradlew testDebugUnitTest
   ```
   Pode haver erros de compilação nos arquivos listados acima: corrija. Depois aplique os achados da revisão (seção abaixo), agora com compilador e testes à mão. O `RecorderServiceTest` às vezes falha por tempo e passa na repetição. Os testes de tela gravam PNGs em `android/app/build/shots/` (`reminders.png`, `reminders-empty.png`): mostre ao Paulo.
2. **Rodar a suíte do servidor no WSL** (comando no `CLAUDE.md`).
3. **Perguntar ao Paulo sobre o trabalho de tema** que veio junto: está pronto? É para manter?
4. **Publicar**, nesta ordem: servidor primeiro (`deploy/vm/build.sh`, `scp`, `install.sh`), depois gerar o APK. Um APK novo com servidor antigo não quebra, mas fica sem lista e sem alarme local.
5. **Testar num celular**: pedir um lembrete para daqui a 2 minutos, fechar o app, ver tocar; repetir em modo avião; testar "Feito", "Adiar 1h" e reiniciar o aparelho com um lembrete pendente.
6. **Antes de liberar para os amigos:** definir o limite mensal padrão no admin, ler o log de uma reflexão noturna em `users/<id>/docs/agent/` e ver uma conversa real com a persona.
7. Seguir o plano: publicar a fase 3 (páginas HTML) quando o Paulo pedir, depois fase 4 (sentidos), fase 5 (mãos), backup.

## Achados da revisão do Kotlin

A revisão leu o código sem compilar. Os caminhos são relativos a `android/app/src/main/java/com/paulo/elumem/`. Do mais grave ao menos grave.

Situação em 2026-12-07:

- **1, corrigido.** `arm` mostra o que venceu nas últimas 24 h e ninguém mostrou (`missed`: o horário mais recente de cada lembrete `say`), então o `rearm` do boot cobre o celular sem rede. Mostrado assim, o lembrete só fica devendo confirmação se a notificação saiu agora (`show(late = true)`), o que resolve o cuidado descrito no item.
- **2, corrigido.** `sync` confere o token depois da resposta e não guarda nada se ele mudou; `clear` virou `suspend` e roda dentro do mesmo `lock`.
- **3, corrigido.** `arm`, `rearm` e as mudanças em `LATER` (`putOff`) rodam em `synchronized(this)`; `sync` salva a lista e arma no mesmo bloco, então um `rearm` com lista antiga não desfaz os alarmes de uma nova.
- **4, corrigido.** `cancel` só devolve `true` se o `sync` passou e o lembrete saiu da lista.
- **5, não feito:** espera a decisão do Paulo.
- **6, corrigido.** `reminderSeen` trata 408, 421, 425 e 429 como "tente de novo".
- **7, não feito,** como a própria revisão sugeriu.

O texto original dos achados:

1. **Lembrete vencido e ainda não mostrado se perde com o celular sem rede** (`push/Reminders.kt`, funções `plan`, `arm` e `rearm`).
   - `plan` descarta o que já venceu e `arm` cancela o alarme de tudo que não está no plano. Nenhum caminho local mostra um lembrete vencido; só o `unseen` do servidor.
   - Efeito A: celular desligado ou reiniciando na hora do lembrete, e sem rede ao ligar: nada toca até a rede voltar.
   - Efeito B: um alarme atrasado pelo sistema (Doze, ou o modo inexato) é cancelado se o processo iniciar ou um `sync` rodar entre a hora marcada e a entrega.
   - Correção sugerida: em `arm`, para cada horário da lista com `due <= now` (janela de umas 24 h), chamar `show` antes de descartar. O `mark` já impede repetição.
   - Cuidado ao corrigir: quando o alarme toca, o `sync` logo em seguida ainda recebe o lembrete na lista (o servidor leva até 15 s para dispará-lo). O `show` não pode registrar uma segunda confirmação pendente nesse caso, senão sobra uma pendência e um job do WorkManager a cada lembrete. O custo aceito é mostrar, sem rede, um lembrete que o servidor já cancelou.
2. **Sair da conta durante um `sync` deixa lista e alarmes da conta anterior** (`push/Reminders.kt`, `sync` contra `clear`).
   - `sync` grava a lista e arma os alarmes depois da chamada de rede, sem conferir a sessão de novo, e `clear` não usa o mesmo `lock`.
   - Se outra pessoa entrar no aparelho, um alarme que sobrou mostra o texto de um lembrete da conta anterior.
   - Correção sugerida: guardar o token no início do `sync` e retornar `false` se ele mudou depois do `Api.reminders`. Melhor: tornar `clear` `suspend` e rodá-lo dentro de `lock.withLock`.
3. **Leitura e escrita sem trava em `LATER` e `ARMED`** (`push/Reminders.kt`).
   - `saveLater(laters().filterNot…)` não é sincronizado; dois adiados entregues juntos podem perder uma remoção, e o lembrete reaparece no próximo `rearm`.
   - `rearm` chama `arm` fora do mutex, em paralelo com o `arm` do `sync`.
   - Correção sugerida: `synchronized(this)` em volta das operações de `LATER` e do corpo de `arm`.
4. **`cancel` ignora o resultado do POST** (`push/Reminders.kt`). Se o cancelamento falhar e a busca da lista passar, devolve `true` e a linha continua na tela sem aviso. Correção sugerida: devolver `true` só se o `sync` passou e o lembrete saiu da lista.
5. **`show` confirma ao servidor mesmo sem notificação.** Com as notificações do app desligadas, `Notifications.showReminder` retorna sem postar, mas o celular diz "seen" e o servidor para de reenviar para os outros aparelhos. Correção sugerida: `showReminder` devolver `Boolean` e só confirmar quando postou. É uma decisão de produto: confirme com o Paulo.
6. **Confirmação tratada como respondida em status transitórios** (`data/Api.kt`, `reminderSeen`). Os códigos 408, 421, 425 e 429 contam como resposta definitiva; o `Outbox.kt` os trata como transitórios. O reenvio do servidor acaba corrigindo, ao custo de pushes a mais.
7. **"Adiar 1h" pode valer duas vezes** (`push/Reminders.kt`, `snooze`). Se o tempo limite de 6 s estourar com o pedido já aceito pelo servidor, o celular arma o adiamento local e o servidor cria o lembrete novo. Janela estreita; pode ficar como está.

Pontos que a revisão não conseguiu confirmar sem rodar:

- `RemindersShotTest.cancelAsksFirst` é o primeiro teste do app que abre um `Dialog` sob Robolectric. Se falhar, a suspeita é o ambiente de teste, não a tela.
- As contagens de alarmes do `RemindersTest` dependem de o `ShadowAlarmManager` tratar como iguais dois `PendingIntent` que só diferem pela URI do `Intent`.
- O lint `ScheduleExactAlarm` deve passar (a chamada vem depois de `canScheduleExactAlarms()`), mas não foi conferido.
- Depois de um push, a confirmação roda numa corrotina solta; com rede lenta o processo pode ser congelado antes do envio. A confirmação atrasa, não se perde.

O contrato com o servidor foi conferido e bate: campos do `GET`, corpos de `seen`, `snooze` e `cancel`, chaves `rid`, `due` e `fid` do push e a tag da notificação.

## Perguntas em aberto para o Paulo

- **WebView para as páginas HTML: respondido em 2026-12-07.** O Paulo aprovou uma tela só, isolada, para as páginas interativas. Está no `CLAUDE.md`.
- **Achado 5 da revisão do Kotlin** (confirmar o lembrete ao servidor só quando a notificação foi mesmo postada) e **o trabalho de tema** (está pronto?) seguem sem resposta.
- **Limite mensal padrão:** hoje é ilimitado, e a reflexão noturna já roda em produção.
- **Backup.** O Paulo achava que já existia backup no R2. Não existe para o Elumem: o R2 da VM é o `trama-backup`, da Trama, que **não pode ser usado**. Falta o Paulo criar um bucket novo com token próprio. O repositório só tem um procedimento manual no `deploy/README.md`.
- **Firebase:** resolvido em 2026-12-07 (ver a atualização no topo). O passo do `deploy/README.md` que manda copiar o `google-services.json` para `android/app/` está desatualizado: o app recebe a configuração do servidor.

## Detalhes que economizam tempo

- No Windows, dois `save` seguidos do mesmo arquivo no mesmo processo falham com `EPERM` no `rename` (o `Disk.wrote` ainda está no `fsync` do arquivo anterior). Só acontece em desenvolvimento no Windows; no Linux não. Para pôr pedidos de teste na fila de um servidor local, use um processo por pedido e termine o script com `process.exit(0)` (o `Disk` mantém o processo vivo).

- **Notificação de lembrete:** tag `elumem-reminder-<rid>-<due>`, id 0. O servidor usa a mesma tag no estilo `notification` do FCM; no estilo `data` (o padrão) quem monta a notificação é o app.
- **Estilo `notification` do FCM:** com o app em segundo plano o Android mostra o push sozinho e o código do app não roda. Nesse caso o app não confirma, e o alarme local toca de novo por cima (mesma tag, segundo som). O padrão `data` não tem esse problema. Se alguém trocar o estilo no admin, isso aparece.
- **Alarme exato:** o manifesto pede `USE_EXACT_ALARM` (Android 13+) e `SCHEDULE_EXACT_ALARM` até o 12. Serve para APK distribuído por fora da loja; na Play Store exigiria justificar.
- **Lembrete cancelado em outro aparelho** ainda toca neste se o app não buscou a lista depois.
- **Lembretes `wake`** aparecem na tela "Lembretes" com o texto que o Elumem escreveu para si mesmo. Se ficar estranho na prática, esconda o texto e deixe só "o Elumem retoma o assunto".
- **`GET /api/reminders` marca o usuário** como "tem app que confirma" (tabela `apps`). A partir daí o servidor reenvia pushes sem confirmação para ele. Um usuário que volte para um APK antigo receberia até 3 repetições de cada lembrete; para desfazer, apague a linha dele em `apps`.
- **Fim de linha:** o working tree no Windows mistura arquivos LF e CRLF (`core.autocrlf=true`). Ao editar por script, normalize e restaure; `grep -c $'\r'` no Git Bash não enxerga CR.
- **Windows sem WSL:** `Disk.fsync` segura arquivos abertos e o `rename` falha com EPERM. Em provas com servidor real, espere ~2,5 s entre turnos.
