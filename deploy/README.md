# Elumem em produção

Guia para rodar o servidor do Elumem numa VPS Linux com Docker e Caddy, criar os acessos dos amigos, trocar chaves e modos, configurar as notificações do app Android e manter backups.

O servidor roda em **um processo só** (não defina `workers`). Os dados ficam em `./data` (o `UNII_DIR` do container): `cloud.db` com contas, chaves e uso, e `users/<id>` com o chat e a memória de cada pessoa.

> **Sem Docker?** Para uma VM que já tem outros serviços e publica tudo por um Cloudflare Tunnel, veja [Sem Docker: VM com Cloudflare Tunnel](#sem-docker-vm-com-cloudflare-tunnel), no fim deste guia. As seções 3 a 5 valem igual; troque `docker compose exec elumem bun Cli.ts` por `elumem-cli`.

## 1. Requisitos

- Uma VPS Linux (Debian/Ubuntu) com 1 vCPU e 1 GB de RAM já basta para poucos usuários.
- Docker com o plugin `docker compose`.
- Um domínio (ou subdomínio) apontando para o IP da VPS (registro `A`, e `AAAA` se houver IPv6).
- Portas 80 e 443 (TCP e UDP) liberadas no firewall. O Caddy pede o certificado HTTPS sozinho.

## 2. Primeiro boot

```sh
git clone <seu repositório> elumem && cd elumem
# (clone na própria VPS: uma cópia vinda do Windows traz finais de linha
# CRLF para hello.md e prompt.txt, e a saudação sai com \r)

# a pasta de dados precisa ser do usuário do container (uid 1000)
mkdir -p data && sudo chown 1000:1000 data

# configurações
cat > .env <<'EOF'
ELUMEM_DOMAIN=elumem.seudominio.com.br
ELUMEM_ADMIN=paulo
# opcionais: dá para colocar as chaves depois, pelo painel
ANTHROPIC_API_KEY=
OPENROUTER_API_KEY=
EOF
chmod 600 .env

docker compose up -d --build
docker compose logs elumem | grep código
```

A última linha mostra algo como:

```
elumem: código de acesso do admin paulo: K7QM-4XP9 (vale 7 dias; use em /admin ou no app)
```

Abra `https://elumem.seudominio.com.br/admin`, digite o código e pronto: você está no painel. O mesmo navegador também fica conectado ao chat web em `/`.

O código aparece nos logs a cada início do servidor **enquanto o admin não tiver nenhuma sessão**. Se perder, gere outro:

```sh
docker compose exec elumem bun Cli.ts code paulo
```

Depois do primeiro boot, proteja o banco (as chaves ficam nele, em texto puro):

```sh
sudo chmod 600 data/cloud.db*
```

## 3. Adicionar amigos

O cadastro é fechado: só o admin cria logins.

1. No painel, em **Usuários → Novo usuário**, escolha o login (letras minúsculas, números e `. _ @ + -`; um e-mail também serve), o nome e o limite mensal.
2. O painel mostra o **código de acesso** e uma mensagem pronta para enviar. O código vale 7 dias e só uma vez.
3. A pessoa instala o app, digita o código e entra.

Pela linha de comando, se preferir:

```sh
docker compose exec elumem bun Cli.ts add ana Ana Souza       # cria e mostra o código
docker compose exec elumem bun Cli.ts code ana                # novo código (invalida o anterior)
docker compose exec elumem bun Cli.ts list
docker compose exec elumem bun Cli.ts block ana
docker compose exec elumem bun Cli.ts unblock ana
```

No painel, abrindo um usuário, dá para ver o uso por tipo de token e por modelo, encerrar sessões (o aparelho sai na hora), bloquear, mudar o limite, tornar admin ou apagar a conta com chat e memória.

Os custos do painel são **estimados** pelo preço de tabela, e os limites são **aproximados**: a mensagem em andamento termina mesmo se passar do limite. O mês vira no dia 1º, no horário de Brasília.

## 4. Chaves e modos

Em **Provedor e chaves**:

- **Modo**: *Anthropic direto* (API oficial, chave `sk-ant-…`) ou *OpenRouter* (mesmos modelos Claude pela OpenRouter, chave `sk-or-…`). A troca vale na **próxima mensagem**, sem reiniciar. O que já está em andamento termina por onde começou.
- **Chaves**: *Substituir* grava a chave no banco (ela nunca volta inteira para a página). *Remover* apaga a do painel e o servidor volta a usar a variável de ambiente do `.env`, se houver.
- **Testar conexão**: manda uma mensagem mínima ao Haiku e mostra latência ou erro. Faça isso depois de trocar uma chave ou o modo.
- **Fixar no provedor Anthropic** (OpenRouter): deixe ligado. Garante cache de prompt, modo rápido e busca na web nativos.
- **Voz**: quem transcreve os áudios do app. *Automático* usa a OpenRouter se houver chave, senão a OpenAI, senão desliga (aí o app usa o ditado do teclado).
- **Cotação do dólar** (opcional): mostra os custos também em reais.

Para girar uma chave: crie a nova no site do provedor, cole em *Substituir*, rode *Testar conexão* e só então revogue a antiga.

O histórico de mudanças fica em **Histórico** (menu do usuário ou rodapé da barra lateral), sem nenhum segredo.

## 5. Notificações no Android (Firebase)

O servidor avisa o app pelo Firebase Cloud Messaging quando o Elumem termina de responder, mesmo com o app fechado. Configure uma vez:

1. Abra o [console do Firebase](https://console.firebase.google.com/) e clique em **Criar projeto** (o Google Analytics é opcional).
2. No projeto, clique em **Adicionar app → Android** e use o nome de pacote **`com.paulo.elumem`** (o `applicationId` do app). O apelido é livre e o SHA-1 não é necessário para push.
3. Baixe o **`google-services.json`**. Ele tem dois usos:
   - no app: copie para `android/app/google-services.json` antes de compilar;
   - no servidor: envie no painel (passo 5).
4. Em **Configurações do projeto → Contas de serviço**, clique em **Gerar nova chave privada** e baixe o JSON. Guarde-o com cuidado: ele permite enviar push em nome do projeto. Não coloque esse arquivo no repositório.
5. No painel, em **Push**, solte os dois arquivos nas áreas indicadas (`service-account.json` e `google-services.json`). Confira se o pacote é `com.paulo.elumem` e deixe o estilo em **Conversa do app** (o padrão: notificação em forma de conversa, com "Responder"). Se algum aparelho com economia de bateria agressiva não receber, troque para **Notificação do sistema**.
6. Abra o app no celular, entre e permita notificações (Android 13 ou mais novo pergunta). O aparelho aparece em *Aparelhos registrados*.
7. Use **Enviar notificação de teste**: deve chegar "Teste de notificação do Elumem".

Se o teste falhar:

- `UNREGISTERED` ou 404: o token daquele aparelho expirou; o servidor já o apagou. Abra o app de novo para registrar outro.
- `SENDER_ID_MISMATCH`: o `google-services.json` do app é de outro projeto que o do servidor. Use os arquivos do mesmo projeto nos dois lados.
- 401/403: a conta de serviço foi revogada ou a API "Firebase Cloud Messaging API (V1)" está desligada em **Configurações do projeto → Cloud Messaging**.
- Alguns aparelhos (Xiaomi, Samsung com economia agressiva) seguram notificações: libere o Elumem na economia de bateria.

## 6. Atualizar

```sh
git pull
docker compose up -d --build
```

Reiniciar corta as respostas em andamento; elas recomeçam sozinhas quando o servidor volta. Prefira atualizar num horário calmo.

## 7. Backups

O que importa está em `./data`. Faça duas coisas, todo dia:

**1. Uma cópia consistente do banco** (pode rodar com o servidor no ar; usa `VACUUM INTO`):

```sh
docker compose exec -T elumem mkdir -p /data/backup
docker compose exec -T elumem bun Cli.ts backup /data/backup/cloud.db
```

**2. Uma cópia dos arquivos para fora da VPS**, logo depois da cópia do banco, com [restic](https://restic.net/) (ou `rclone sync ./data remote:elumem`):

```sh
restic -r <seu repositório restic> backup ./data
restic -r <seu repositório restic> forget --keep-daily 7 --keep-weekly 4 --keep-monthly 6 --prune
```

Os chats são arquivos JSON que só crescem, então copiar com o servidor rodando é seguro o bastante. Exemplo de cron diário (`crontab -e`, ajuste o caminho):

```
30 4 * * * cd /home/paulo/elumem && docker compose exec -T elumem bun Cli.ts backup /data/backup/cloud.db && restic -r <repo> backup ./data --quiet
```

**Teste a restauração a cada três meses**: restaure numa pasta de rascunho (`restic restore latest --target /tmp/elumem-teste`), copie `data/backup/cloud.db` por cima de `data/cloud.db` nessa cópia e suba um container apontando para ela em outra porta. Se o painel abre e os chats aparecem, o backup está bom.

## 8. Segurança

- `chmod 600 .env data/cloud.db*`: as chaves ficam nesses arquivos.
- Opcional: limite o painel a um IP fixo descomentando o bloco `@admin` em `deploy/Caddyfile` (troque o IP de exemplo) e rode `docker compose restart caddy`.
- O `/api/code` limita tentativas erradas (5 por rede a cada 15 minutos). Códigos valem 7 dias e uma vez só.
- Encerrar a sessão de alguém no painel desconecta o aparelho na hora. Bloquear para o uso, mas mantém as sessões.

## 9. Problemas comuns

| Sintoma | O que fazer |
|---|---|
| `permission denied` em `/data` nos logs | `sudo chown -R 1000:1000 data` e `docker compose up -d` |
| O Caddy não consegue certificado | Confira o DNS do domínio e se as portas 80/443 estão abertas |
| `defina ELUMEM_DOMAIN no .env` | Crie o `.env` ao lado do `docker-compose.yml` (passo 2) |
| As mensagens falham logo após trocar o modo | Falta a chave daquele modo: veja **Provedor e chaves → Testar conexão** |
| Código "inválido ou expirado" | Gere outro no painel ou com `bun Cli.ts code <login>`; cada código vale uma vez |
| O painel diz "Esta conta não é de administrador" | Entre com o código do login em `ELUMEM_ADMIN`, ou torne a conta admin pelo painel de outro admin |

## Sem Docker: VM com Cloudflare Tunnel

Para uma VM Ubuntu que já roda outros serviços, não abre portas no firewall e publica tudo por um Cloudflare Tunnel. Nada é instalado além de dois executáveis: o Bun vai embutido neles.

- O servidor escuta só em `127.0.0.1:8788`, roda como o usuário de sistema `elumem` e tem teto de memória (`MemoryMax=400M`, `CPUWeight=50`), para um pico não atrapalhar os outros serviços.
- Os dados ficam em `/var/lib/elumem` e as configurações em `/etc/elumem.env` (root, 600). As chaves de API entram pelo painel, não pelo arquivo.
- `UNII_IP_HEADER=cf-connecting-ip` faz o limite de tentativas de código contar pelo IP real que o Cloudflare informa. Atrás do tunnel, o `X-Forwarded-For` guarda o que o cliente mandou e pode ser forjado.

**1. Compilar** (no Windows, com o Bun do WSL Ubuntu):

```sh
wsl -d Ubuntu -e bash /mnt/c/Users/Paulo/projects/elumem/deploy/vm/build.sh
```

Gera `~/elumem-build/out/elumem` (o servidor) e `~/elumem-build/out/elumem-cli` (as ferramentas do admin), já com finais de linha LF.

**2. Enviar e instalar** (o `install.sh` é idempotente e serve também para atualizar; guarda a versão anterior como `*.prev`):

```sh
ssh usuario@vm "mkdir -p /tmp/elumem-upload"
scp ~/elumem-build/out/elumem ~/elumem-build/out/elumem-cli deploy/vm/elumem.service usuario@vm:/tmp/elumem-upload/
ssh usuario@vm "sudo bash -s https://elumem.seudominio.com.br" < deploy/vm/install.sh
```

**3. Publicar:** no painel da Cloudflare, abra **Networking → Tunnels → (o tunnel da VM) → Routes → Add route → Published application**. Escolha o hostname (o mesmo do passo 2) e use como Service URL `http://localhost:8788`, com o `http://` explícito. O WebSocket passa pelo tunnel sem configuração extra.

**4. Primeiro acesso:**

```sh
sudo journalctl -u elumem | grep código      # o código do admin
elumem-cli code paulo                         # ou um novo
```

**Operar:**

| Tarefa | Comando |
|---|---|
| Estado e logs | `systemctl status elumem` · `journalctl -u elumem -f` |
| Logins | `elumem-cli add ana Ana Souza` · `elumem-cli list` · `elumem-cli block ana` |
| Cópia do banco | `elumem-cli backup /var/lib/elumem/backup/cloud.db` |
| Voltar à versão anterior | `sudo cp -p /opt/elumem/elumem.prev /opt/elumem/elumem && sudo cp -p /etc/systemd/system/elumem.service.prev /etc/systemd/system/elumem.service && sudo systemctl daemon-reload && sudo systemctl restart elumem` |

**Backup para fora da VM** (`deploy/vm/backup.sh`, uma vez por dia às 05:30 de Brasília):

O script faz a cópia consistente do banco (`elumem-cli backup`), envia `/var/lib/elumem` inteiro com [restic](https://restic.net/) para um bucket e mantém 7 cópias diárias, 4 semanais e 6 mensais. O restic cifra tudo na própria VM antes de enviar, o que importa porque as chaves de API ficam no `cloud.db`. Os chats e a memória são arquivos, não SQLite, então um Litestream só do `cloud.db` não bastaria.

1. Crie um bucket **só do Elumem** (no Cloudflare R2, por exemplo) e um token de leitura e escrita restrito a ele. Não reaproveite bucket nem token de outro serviço da VM.
2. No seu PC, escreva um arquivo `elumem-backup.env` com quatro linhas. A senha do repositório é inventada por você, longa e aleatória: **guarde-a também fora da VM** (gerenciador de senhas). Sem ela, o backup não abre.

   ```
   RESTIC_REPOSITORY=s3:https://<conta>.r2.cloudflarestorage.com/<bucket>
   RESTIC_PASSWORD=<senha longa e aleatória>
   AWS_ACCESS_KEY_ID=<id do token do bucket>
   AWS_SECRET_ACCESS_KEY=<segredo do token>
   ```

3. Instale o restic na VM (é o único pacote; o resto são arquivos do Elumem) e envie tudo. O arquivo com os segredos vai pelo stdin do ssh, nunca pela linha de comando:

   ```sh
   ssh usuario@vm "sudo apt-get install -y restic"
   ssh usuario@vm "sudo install -m 600 -o root -g root /dev/stdin /etc/elumem-backup.env" < elumem-backup.env
   ssh usuario@vm "mkdir -p /tmp/elumem-upload"
   scp deploy/vm/backup.sh deploy/vm/elumem-backup.service deploy/vm/elumem-backup.timer usuario@vm:/tmp/elumem-upload/
   ssh usuario@vm "sudo bash -s" < deploy/vm/backup-install.sh
   ```

   O instalador cria o repositório se o bucket estiver vazio, liga o timer e já faz o primeiro backup. Depois, apague o `elumem-backup.env` do PC.

O painel admin mostra em **Visão geral** quando foi o último backup e se ele falhou ou atrasou (mais de um dia e meio sem cópia).

| Tarefa | Comando |
|---|---|
| Rodar agora | `sudo systemctl start elumem-backup` |
| Ver o que houve | `journalctl -u elumem-backup -n 40` · `systemctl list-timers elumem-backup.timer` |
| Listar as cópias | `sudo bash -c 'set -a; . /etc/elumem-backup.env; restic snapshots'` |
| Restaurar numa pasta de rascunho | `sudo bash -c 'set -a; . /etc/elumem-backup.env; restic restore latest --target /tmp/elumem-restauro'` |

Na pasta restaurada, o banco é o `backup/cloud.db` (copie por cima de `cloud.db`); o `recall.db` de cada usuário não vai no backup e se refaz sozinho. **Teste a restauração a cada três meses.**

O backup não leva o `heard.json` de cada usuário: são as mensagens do WhatsApp, que a política de privacidade promete guardar no máximo 3 dias. Também não leva as cópias manuais `backup/cloud-antes-*`, que o próprio script apaga depois de 30 dias.

**Uma vez, ao instalar o `backup.sh` que passou a excluir esses arquivos (2026-12-08):** as cópias feitas antes ainda podem ter esses arquivos. Reescreva-as sem eles e limpe o repositório:

```sh
sudo bash -c 'set -a; . /etc/elumem-backup.env; restic find heard.json "cloud-antes-*"'
sudo bash -c 'set -a; . /etc/elumem-backup.env; restic rewrite --tag elumem --host elumem --forget --exclude heard.json --exclude "/var/lib/elumem/backup/cloud-antes-*" && restic prune --max-unused 0'
```
