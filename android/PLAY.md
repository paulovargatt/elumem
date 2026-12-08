# Elumem na Play Store: teste interno

Passo a passo para pôr o Elumem no **teste interno** da Google Play. Ele serve até 100 pessoas convidadas por e-mail, e a instalação vem da loja, o que tira o bloqueio do Play Protect que o APK enviado pelo WhatsApp sofreu.

As regras foram conferidas nas páginas oficiais do Google em 2026-12-08. Os nomes dos botões podem mudar um pouco no console.

## O que já está pronto no código

- **AAB:** `./gradlew bundleRelease` em `android/`. Sai em `app/build/outputs/bundle/release/app-release.aab`.
  - Assinado com a chave de `~/.elumem-keys/`.
  - Aponta para a produção, com `targetSdk 36`, que é o mínimo exigido desde 31/08/2026.
  - As bibliotecas nativas estão alinhadas a 16 KB.
- **Permissões que o Play recusaria:** `USE_EXACT_ALARM` saiu do manifesto. O Play só aceita essa permissão em apps de relógio e de agenda, e ela travaria até o teste interno.
  - No lugar entrou `SCHEDULE_EXACT_ALARM`. No Android 14 ou mais novo ela vem negada, numa instalação nova e também em quem atualizar do 0.5.1.
  - Sem ela, o alarme local do lembrete pode tocar até uma hora depois. Com internet, o push do servidor chega no minuto.
  - Enquanto ela estiver negada, aparece em Ajustes a linha **"Lembretes no minuto certo"**. O toque abre a tela "Alarmes e lembretes" do Android; ligada a permissão, os alarmes são rearmados exatos na hora.
  - Depois de instalar, confira com `adb shell appops get com.paulo.elumem SCHEDULE_EXACT_ALARM`.
- **Aviso do WhatsApp:** a política de dados do Play exige um aviso dentro do app, logo antes do consentimento. O aviso agora diz:
  - o que é lido;
  - que as mensagens vão ao servidor;
  - que uma IA (Claude, da Anthropic) as lê;
  - que nada fica mais de 3 dias.
  O botão "Agora não" aparece visível.
- **Política de privacidade:** fica em `https://elumem.automamkt.com/privacidade`, servida pelo próprio servidor (`web/privacidade.html`). O app tem o link em Ajustes → "Política de privacidade".
  - **Ela só existe depois que o servidor novo for publicado.** Publique o servidor antes de enviar o AAB.

## 1. Conta de desenvolvedor (uma vez)

1. Entre em https://play.google.com/console com a conta Google que vai ser a dona do app.
2. Escolha conta **pessoal**. A conta de organização só é obrigatória para apps de finanças, saúde, VPN e governo.
3. Pague a taxa única de **US$ 25**. O pagamento é com cartão de crédito ou débito no seu nome; pré-pago não serve.
4. Faça a verificação de identidade:
   - nome e endereço vêm do perfil de pagamentos do Google;
   - pode ser pedido um documento com foto;
   - e-mail e telefone de contato são confirmados por código.
5. **Verificação do aparelho:** no celular (Android 10 ou mais novo, sem root), instale o app **Play Console** e confirme por ele. Leva menos de um minuto.
   - O Google exige isso de contas pessoais novas antes de disponibilizar um app. Faça logo no começo.

A regra dos "12 testadores por 14 dias" vale só para publicar em **produção**. O teste interno não tem essa exigência.

## 2. Criar o app

Em **Criar app**:

- Nome: **Elumem**.
- Idioma padrão: português (Brasil).
- Tipo: **App**. Preço: **Gratuito**.
- Aceite as declarações.

O pacote (`com.paulo.elumem`) fica fixo no primeiro envio de AAB e não muda mais.

## 3. Chave de assinatura: decidir ANTES do primeiro envio

O Play assina o que entrega às pessoas. Há dois caminhos:

**A) Recomendado: enviar a nossa chave.** O Play passa a assinar com a mesma chave que já assina os APKs.

- O Elumem que já está no seu celular (0.5.1, instalado pelo cabo) atualiza pela loja sem desinstalar.
- `adb install -r` de um APK release feito no PC continua funcionando por cima da versão da loja.
- Como fazer:
  1. No primeiro lançamento, na seção **Assinatura de apps**, escolha **Alterar chave de assinatura** e depois a opção de **exportar e enviar** a chave de um keystore Java.
  2. O console mostra um comando com a ferramenta **PEPK**. Baixe o `pepk.jar` e o arquivo de chave pública de criptografia pelos links do próprio console.
  3. Rode o comando no PC com `--keystore` apontando para `~/.elumem-keys/elumem-release.jks`. O alias está em `keystore.properties`. As senhas você digita no terminal: não ponha senha na linha de comando.
  4. Envie o `.zip` gerado.
- Não crie uma chave de upload separada. A mesma chave continua assinando o AAB, e o `build.gradle.kts` já faz isso com uma configuração só.
- O que se perde: o Google guarda uma cópia da chave, e talvez o app não receba agora a assinatura "híbrida" nova do Android 17. Ela pode ser pedida depois.

**B) Deixar o Google gerar a chave (o padrão, sem fazer nada).**

- A nossa chave vira só a chave de upload.
- O app instalado pelo cabo tem outra assinatura. Você precisa desinstalar uma vez e entrar com um código novo; a memória fica no servidor.
- Depois disso, para instalar fora da loja, use o APK que o console gera em **Pacotes de apps → Downloads**, ou o compartilhamento interno de apps. Um APK feito no PC não instala mais por cima.

A troca de chave só é possível até o primeiro lançamento em teste aberto ou produção. Mesmo assim, decida antes de enviar o primeiro AAB.

## 4. Conteúdo do app (Política → Conteúdo do app)

Preencha antes de lançar. Um alerta pendente aqui bloqueia qualquer publicação, inclusive no teste interno.

- **Política de privacidade:** `https://elumem.automamkt.com/privacidade`.
  - Abra o link num navegador anônimo antes, para conferir que a página abre sem desafio do Cloudflare.
- **Anúncios:** não contém.
- **Acesso ao app:** todo o app depende de login.
  - Explique que o acesso é por convite, com código de uso único de 8 caracteres que vale 7 dias.
  - Se o Google pedir para revisar, gere um código com `elumem-cli code <login>` para uma conta de teste e coloque nas instruções.
- **Classificação de conteúdo:** responda ao questionário. É um assistente de conversa, sem violência, apostas ou conteúdo adulto.
- **Público-alvo:** 18 anos ou mais.
- **Serviço em primeiro plano (microfone):** o app grava voz com um serviço em primeiro plano, `RecorderService`, do tipo `microphone`. O Google pede, para cada tipo:
  - uma descrição: "Grava a mensagem de voz que o usuário começou tocando no microfone, mesmo se ele sair do app durante a gravação";
  - o impacto se a tarefa for interrompida: "A gravação seria perdida no meio";
  - o caso de uso: **Acesso a áudio em segundo plano** / gravação de voz;
  - **um vídeo** (link do YouTube não listado, por exemplo) que mostre a pessoa tocando no microfone e a gravação acontecendo. Grave a tela do celular: abrir o Elumem, tocar no microfone, falar, sair para a tela inicial e voltar, ainda gravando.
- **Segurança dos dados:** um app só no teste interno está **dispensado**. Preencha quando for para teste fechado ou produção (detalhes no fim).
- **Apps de notícias, governo, finanças, saúde:** não se aplica.

Sobre a leitura das notificações do WhatsApp: não há formulário de declaração no Play para isso. O que a política exige é o aviso claro dentro do app, antes do consentimento, e a política de privacidade. As duas coisas já estão feitas.

## 5. Testadores e lançamento

1. **Testar → Teste interno → Testadores:** crie uma lista de e-mails e salve.
   - Use o e-mail da conta Google de cada pessoa, inclusive a sua.
   - A lista é digitada separada por vírgula, ou enviada em CSV com um e-mail por linha.
   - O CSV não pode ter BOM, e enviar um CSV substitui a lista inteira.
2. **Criar nova versão:** envie o `app-release.aab`.
   - Ele precisa ter sido gerado depois da última mudança no manifesto (`./gradlew clean bundleRelease`).
   - Para conferir que a permissão barrada não está nele, rode `unzip -p app/build/outputs/bundle/release/app-release.aab base/manifest/AndroidManifest.xml | grep -ac USE_EXACT_ALARM`. Precisa dar 0.
   - Nome da versão: `0.6.0 (7)`.
   - Notas da versão, em pt-BR: "Primeira versão pela loja: onboarding, páginas interativas, respostas em ritmo de leitura".
3. **Revisar versão → Iniciar lançamento no teste interno.**
4. Espere o status **Publicado**. O link de participação só aparece depois disso.
   - No primeiro envio pode levar algumas horas.
   - Nas primeiras 48 horas o app pode aparecer com nome e página provisórios.
5. Copie o **link de participação** e mande para os testadores. Cada um, no celular:
   1. abre o link com a mesma conta Google da lista;
   2. toca em **Aceitar** / "Participar";
   3. toca no link da Play Store e em **Instalar**.
   O app não aparece na busca da loja: só pelo link.
6. Cada pessoa entra com um código seu (`elumem-cli code <login>` na VM), como antes.

## 6. Atualizações

1. Suba o `versionCode` em `android/app/build.gradle.kts`. Ele precisa ser maior a cada envio.
2. Rode `./gradlew bundleRelease`.
3. Em **Teste interno → Criar nova versão**, envie o AAB.

As atualizações chegam em minutos.

Publique sempre o servidor antes do AAB, como com o APK.

## Para depois: teste fechado ou produção

- **Segurança dos dados:** marque como coletados:
  - Mensagens: o chat e as do WhatsApp;
  - Áudio: voz;
  - Fotos;
  - Localização aproximada;
  - Agenda;
  - Informações pessoais: nome;
  - Atividade no app;
  - IDs do dispositivo: token do Firebase.

  Para cada um: não compartilhado (os provedores de IA processam em nome do app), criptografado em trânsito, com pedido de exclusão.
- **Exclusão de conta:** o Play pode pedir um caminho dentro do app e uma página web para pedir a exclusão. Hoje a política manda pedir ao administrador.
- **Produção** exige, para conta pessoal criada depois de 13/11/2023, um teste fechado com 12 pessoas inscritas por 14 dias seguidos.
