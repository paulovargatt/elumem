# Andamento em 2026-12-06 (para quem fizer o pull)

Este arquivo é a passagem de bastão de uma sessão longa. O `CLAUDE.md` continua sendo a referência do projeto; aqui fica só o que foi feito nesta leva, o que não foi verificado e o que falta. Responda ao Paulo em português do Brasil.

## Resumo em três linhas

- Nada disto está em produção. O servidor em produção ainda é o do commit anterior.
- O lado do servidor foi testado e provado num servidor real com o provedor de IA e o FCM simulados.
- O lado Android foi escrito **sem compilar**: a máquina desta sessão não tinha JDK nem Android SDK. O primeiro passo na máquina nova é compilar e rodar os testes do app.

## O plano combinado com o Paulo

O Paulo aprovou este plano, nesta ordem:

1. **Busca na memória** (só servidor). Feito.
2. **Lembretes confiáveis** (servidor + Android). Servidor feito e provado; Android escrito sem compilar.
3. **Páginas HTML**: uma ferramenta `page(nome, título, html)` para o Elumem escrever resumos bonitos e o app mostrar. Não começado.
4. **Celular como sentidos**: o app informa de tempos em tempos a cidade e a agenda, e isso aparece no contexto do turno (`Chat.context`). Não começado.
5. **Celular como mãos**: criar evento na agenda, alarme; cerca geográfica depois. Não começado.
6. **Backup para fora da VM**: script + timer em `deploy/vm/`. Não começado.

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
- Uma revisão independente do Kotlin dos lembretes foi pedida e **não tinha terminado** quando este commit foi feito. Considere que ela não existe: revise ao compilar.
- Nada foi visto num celular de verdade: alarme com o app fechado, comportamento em Doze, botões da notificação, rearmar depois de reiniciar.
- Nada foi visto com um modelo de verdade: persona, entrevista do perfil, qualidade da reflexão noturna, uso de `recall`.
- O adiar por `{reminder, due}` (o que o app usa) tem teste unitário no servidor, mas não passou pela prova no servidor real.

## Próximos passos, em ordem

1. **Compilar e testar o app** (máquina com Android Studio):
   ```sh
   cd android && ./gradlew testDebugUnitTest
   ```
   Espere erros de compilação nos arquivos listados acima e corrija. O `RecorderServiceTest` às vezes falha por tempo e passa na repetição. Os testes de tela gravam PNGs em `android/app/build/shots/` (`reminders.png`, `reminders-empty.png`): mostre ao Paulo.
2. **Rodar a suíte do servidor no WSL** (comando no `CLAUDE.md`).
3. **Perguntar ao Paulo sobre o trabalho de tema** que veio junto: está pronto? É para manter?
4. **Publicar**, nesta ordem: servidor primeiro (`deploy/vm/build.sh`, `scp`, `install.sh`), depois gerar o APK. Um APK novo com servidor antigo não quebra, mas fica sem lista e sem alarme local.
5. **Testar num celular**: pedir um lembrete para daqui a 2 minutos, fechar o app, ver tocar; repetir em modo avião; testar "Feito", "Adiar 1h" e reiniciar o aparelho com um lembrete pendente.
6. **Antes de liberar para os amigos:** definir o limite mensal padrão no admin, ler o log de uma reflexão noturna em `users/<id>/docs/agent/` e ver uma conversa real com a persona.
7. Seguir o plano: fase 3 (páginas HTML), fase 4 (sentidos), fase 5 (mãos), backup.

## Perguntas em aberto para o Paulo

- **WebView para as páginas HTML.** O `CLAUDE.md` diz "app nativo, sem WebView". A fase 3 precisa de **uma** tela de visualização isolada com WebView (sem acesso à sessão, sem rede além do próprio HTML). O Paulo pediu o recurso, mas não confirmou essa exceção em palavras. Confirme antes de escrever e registre no `CLAUDE.md`.
- **Backup.** O Paulo achava que já existia backup no R2. Não existe para o Elumem: o R2 da VM é o `trama-backup`, da Trama, que **não pode ser usado**. Falta o Paulo criar um bucket novo com token próprio. O repositório só tem um procedimento manual no `deploy/README.md`.
- **Firebase** continua pendente (projeto `com.paulo.elumem`, `service-account.json` e `google-services.json` em admin → Push). Sem isso não há push, e os lembretes dependem só do alarme local e de o app estar aberto.

## Detalhes que economizam tempo

- **Notificação de lembrete:** tag `elumem-reminder-<rid>-<due>`, id 0. O servidor usa a mesma tag no estilo `notification` do FCM; no estilo `data` (o padrão) quem monta a notificação é o app.
- **Estilo `notification` do FCM:** com o app em segundo plano o Android mostra o push sozinho e o código do app não roda. Nesse caso o app não confirma, e o alarme local toca de novo por cima (mesma tag, segundo som). O padrão `data` não tem esse problema. Se alguém trocar o estilo no admin, isso aparece.
- **Alarme exato:** o manifesto pede `USE_EXACT_ALARM` (Android 13+) e `SCHEDULE_EXACT_ALARM` até o 12. Serve para APK distribuído por fora da loja; na Play Store exigiria justificar.
- **Lembrete cancelado em outro aparelho** ainda toca neste se o app não buscou a lista depois.
- **Lembretes `wake`** aparecem na tela "Lembretes" com o texto que o Elumem escreveu para si mesmo. Se ficar estranho na prática, esconda o texto e deixe só "o Elumem retoma o assunto".
- **`GET /api/reminders` marca o usuário** como "tem app que confirma" (tabela `apps`). A partir daí o servidor reenvia pushes sem confirmação para ele. Um usuário que volte para um APK antigo receberia até 3 repetições de cada lembrete; para desfazer, apague a linha dele em `apps`.
- **Fim de linha:** o working tree no Windows mistura arquivos LF e CRLF (`core.autocrlf=true`). Ao editar por script, normalize e restaure; `grep -c $'\r'` no Git Bash não enxerga CR.
- **Windows sem WSL:** `Disk.fsync` segura arquivos abertos e o `rename` falha com EPERM. Em provas com servidor real, espere ~2,5 s entre turnos.
