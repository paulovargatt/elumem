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
- Dados: SQLite `cloud.db` e chats em JSONL, em `UNII_DIR/users/<id>`.
- Estilo: cada arquivo começa com um comentário de cabeçalho. Siga o estilo do arquivo que está editando.

**Android:** fica em `android/`, pacote `com.paulo.elumem`.

- Versões: Kotlin 2.4, Compose BOM 2026.12, AGP 9.3, minSdk 28, targetSdk 36.
- O endereço do servidor é definido na compilação: `-PelumemServer=https://...`.
- O Firebase é inicializado com a configuração que o servidor envia, então o app não usa `google-services.json`.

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

## Estado em 2026-12-06 e o que falta

- O servidor está no ar e o Paulo já entrou no admin e cadastrou a chave.
- O APK release 0.1.0 foi gerado. Ainda não foi confirmado num celular de verdade.
- Uma auditoria de segurança encontrou 0 problemas críticos ou altos. As correções estão **neste commit, mas ainda não estão em produção**:
  - as rotas de login por email/terminal do upstream respondem 404;
  - corpo de requisição limitado a 64 KB, salvo `/api/act`;
  - limites por tipo de envio: mensagem com até 20 imagens de 20 MB, voz até 25 MB, importação até 100 MB;
  - imagens acima de 16 megapixels são recusadas antes de decodificar;
  - no máximo 4 subagentes por `spawn`;
  - cabeçalhos de segurança e erros 500 genéricos;
  - sandbox systemd mais forte (exposição 1.3);
  - no Android, o endereço do servidor só pode ser trocado em build de debug, e o app só aceita imagens compartilhadas por `content://`.
  - Antes de publicar: rode os testes, gere a build (`build.sh`), faça o deploy e gere o APK novo.
- **Pendências:**
  - Firebase: o Paulo cria o projeto `com.paulo.elumem` e envia o `service-account.json` e o `google-services.json` em admin → Push.
  - Backup para fora da VM: ainda não existe. Use restic ou rclone com bucket e token próprios, nunca o `trama-backup`. O Litestream não cobre os chats em JSONL.
  - Definir no admin um **limite mensal padrão** e um teto de gasto no painel do provedor da chave. Hoje o padrão é ilimitado.
  - Rodar `bun smoke.ts` com chaves reais.
  - Bloquear um usuário não encerra as sessões dele. Para cortar o acesso, use "Encerrar sessões".
- Commit e push só quando o Paulo pedir.
