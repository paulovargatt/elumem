# Andamento em 2026-12-06 (para quem fizer o pull)

Este arquivo é a passagem de bastão de uma sessão longa. O `CLAUDE.md` continua sendo a referência do projeto; aqui fica só o que foi feito nesta leva, o que não foi verificado e o que falta. Responda ao Paulo em português do Brasil.

## Atualização em 2026-12-07 (sessão seguinte, na máquina com Android Studio)

Esta seção vale mais que o resto do arquivo onde os dois divergirem.

- **Pull feito.** A pasta desta máquina tinha uma segunda leva de endurecimento sem commit (descrita no `CLAUDE.md`, em "Segunda leva de endurecimento"). Ela foi reaplicada por cima do pull sem conflito e **continua sem commit**, junto com as correções abaixo.
- **O app compilou de primeira** e os testes passaram: `./gradlew testDebugUnitTest lintDebug` dá 185 testes, 0 falhas, lint com 0 erros (o `ScheduleExactAlarm` não aparece). As dúvidas da revisão sobre o `Dialog` no Robolectric e a contagem de alarmes não se confirmaram.
- **Achados da revisão do Kotlin:** corrigidos os de número 1, 2, 3, 4 e 6, com testes novos em `RemindersTest.kt`. O 5 espera a decisão do Paulo e o 7 ficou como está. Detalhes na seção dos achados.
- **Suíte do servidor:** o Ubuntu do WSL não subiu nesta máquina (`HCS_E_CONNECTION_TIMEOUT`, três tentativas; o `wsl --shutdown` não foi usado porque derrubaria os contêineres `redis` e `mysql` do Docker Desktop). A suíte rodou no Windows: 144 passam e 5 falham, todas da lista já conhecida do Windows (as 3 de `/tmp` do `Cloud.test.ts`, "an act's body is capped by its kind" e "a turn's wait names the model it runs on"). **Falta a confirmação no Linux.**
- **Suíte no Linux, depois:** o WSL voltou mais tarde na mesma sessão. `bun test --isolate` dá 148 de 148, três vezes seguidas. A primeira rodada depois do `rsync` teve uma falha sem nome que não se repetiu e cujo log não foi guardado.
- **Publicado em 2026-12-07, a pedido do Paulo:**
  - commits `d8963a3` e `1bc5a97` (o segundo regera o `web/app.js`, que estava atrás do `web/src/main.ts`); **sem push**;
  - servidor em produção com esses commits: cópia do banco antes (`/var/lib/elumem/backup/cloud-antes-2026-12-07.db`), `install.sh`, serviço ativo, `/api/reminders` responde 401 sem sessão e `/api/login` responde 404, por dentro e pelo endereço público; a Trama seguiu ativa;
  - APK release 0.2.0 (versionCode 2) em `android/app/build/outputs/apk/release/app-release.apk`, assinado com a chave de sempre.
- **Próximo passo:** testar no celular (item 5 da lista "Próximos passos") e as perguntas em aberto para o Paulo. O trabalho de tema entrou no APK como veio; o Paulo ainda não disse se está pronto.

## Resumo em três linhas

- Em 2026-12-06 nada disto estava em produção; foi publicado em 2026-12-07 (ver a atualização acima).
- O lado do servidor foi testado e provado num servidor real com o provedor de IA e o FCM simulados.
- O lado Android foi escrito sem compilar, na máquina anterior. Em 2026-12-07 ele compilou e passou nos testes (ver a atualização acima); ainda não foi visto num celular.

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
7. Seguir o plano: fase 3 (páginas HTML), fase 4 (sentidos), fase 5 (mãos), backup.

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
