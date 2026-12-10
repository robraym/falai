# Falai

Aplicativo Android nativo em **Java**, com texto e emojis, foto de perfil, login Google, descoberta de contatos por e-mail e o visual do Alertou.

Conversas e Contatos mostram o selo de presença online/offline com o tempo desde a última atividade informada. Em Contatos, tocar na foto abre o perfil público; tocar no nome ou no restante da linha abre a conversa.

O nome do perfil tem prioridade sobre o nome da agenda e é acompanhado em tempo real nas linhas visíveis, no cabeçalho do chat e no perfil público. Alterar o nome publica apenas esse campo em `profileNames/{uid}`, sem expor e-mail ou outros dados privados. Perfis antigos sem esse documento usam o nome disponível até o próximo salvamento do perfil; o aparelho que exibe a conversa precisa da versão atualizada. As notificações consultam o nome atual no servidor.

Segurar uma conversa oferece Excluir conversa, Limpar conversa e Cancelar. Limpar esconde o histórico anterior apenas para o usuário e mantém a conversa na lista; excluir também a retira da lista até uma nova mensagem. O histórico do outro participante é preservado.

Em Ajustes, Duração padrão das mensagens oferece Desativado (padrão), 6 horas, 12 horas, 24 horas, 7 dias ou 90 dias, sincronizado por conta em `messageDefaults/{uid}`. Uma alteração do padrão passa a valer para novas mensagens no próximo envio, inclusive em conversas existentes, conforme a configuração mais recente. Mensagens antigas mantêm o prazo original. Dentro da conversa, qualquer participante pode tocar no aviso ou abrir Mensagens temporárias pelo menu da conversa para mudar/desativar o prazo compartilhado. O seletor traz a explicação e salva ao tocar na duração; exige conexão para confirmar no servidor.

Cada nova mensagem recebe do servidor uma data `expiresAt` com o prazo vigente no envio, tanto para quem envia como para quem recebe. Trocar/desativar o prazo preserva as datas das mensagens anteriores; mensagens permanentes anteriores continuam permanentes. O app oculta as expiradas ao atualizar a tela e a cada minuto enquanto aberto, sem enviar leitura por causa da expiração. O push é limitado pela validade da mensagem e não é enviado após expirar; avisos no Android compatível também recebem tempo de remoção automática. Contagens de não lidas descontam expirações em intervalos de minuto. Os dois aparelhos precisam da versão atualizada. Um corte local de histórico já aplicado por uma versão anterior fica congelado, sem novas limpezas por aquele mecanismo.

O cron do Worker remove gradualmente o texto das mensagens expiradas (até duas por execução), cancela sua fila de notificação e conserva somente metadados mínimos para impedir repetição de UUIDs antigos. Há uma escrita extra na fila de expiração por mensagem temporária e leituras/escritas de limpeza, consumindo as cotas gratuitas existentes. Os metadados e avisos de configuração também ocupam espaço; não há promessa de armazenamento ilimitado nem uso de TTL pago do Firestore.

A lista de conversas destaca mensagens não lidas com um selo na cor escolhida e contagem até 99+. O contador é mantido pelo servidor no resumo da conversa, sem buscar todo o histórico para cada linha; diminui conforme as mensagens são visualizadas e respeita exclusões e limpeza da conversa. Resumos antigos sem contagem mostram um ponto quando a última mensagem recebida ainda não foi lida. As notificações das mensagens lidas são removidas após a confirmação do servidor.

As notificações usam a foto circular do remetente, com a inicial como alternativa. O aviso é publicado imediatamente; se necessário, a miniatura é buscada depois e o aviso existente é atualizado sem repetir o som. A foto utiliza o cache compartilhado por dez minutos; uma atualização pode consumir uma leitura adicional do Firestore.

O seletor de cores oferece 30 opções com amostras, prévia e variações para tema claro e escuro. Ocupa 90% da altura disponível, com a grade rolável e o botão Fechar sempre acessível; a escolha anterior é preservada.

A conversa mostra avisos curtos de sistema, centralizados na lista, com relógio, autoria e duração, incluindo desativação. Tocar em qualquer aviso abre as opções com a duração atual da conversa, mesmo para quem não configurou. Cada alteração fica em `chats/{id}/timerEvents`, com leitura exclusiva dos participantes e escrita pelo servidor. A tela acompanha até 50 alterações recentes; avisos ficam ocultos na pesquisa e não entram nos checks de leitura. O cabeçalho não tem aviso fixo. A divulgação antiga por aparelho permanece apenas para compatibilidade de clientes antigos e não determina os novos prazos compartilhados.

O seletor ampliado organiza 120 emojis em seis categorias e mantém até 24 recentes em uma fileira horizontal no topo, salvos por conta no aparelho. Os balões enviados e recebidos usam um contorno contínuo com bicos espelhados.

A lupa dentro da conversa começa no canto inferior direito e pode ser arrastada, com posição salva. Ela filtra as mensagens já carregadas, ignorando diferenças de acentos e maiúsculas. O botão de mensagens anteriores permite ampliar o histórico pesquisado sem baixar toda a conversa automaticamente.

O cabeçalho da conversa mostra “digitando…” e presença no Falai. A digitação é renovada no máximo a cada quatro segundos, encerrada após 2,5 segundos sem alterações e expira após oito segundos se a conexão cair. A presença usa sessões por instalação, atualizadas a cada 30 segundos enquanto o app está em primeiro plano, com tela interativa e desbloqueada. Sem encerramento normal, o estado online expira em até 70 segundos após a última atualização. “Visto há…” representa a última atividade informada pelo app, não um monitoramento geral do aparelho. Esses estados consomem leituras/escritas da cota do Firestore.

A tela de dados da pessoa, aberta ao tocar na foto ou no nome no cabeçalho da conversa, mostra nome e código da versão do APK da instalação registrada mais recentemente. A lista de Contatos não mostra essa informação. Versões antigas exibem “Versão não informada”. A versão é informada pelo cliente e não é uma atestação de integridade. A versão atual do projeto é 1.1 (código 2).

O botão de telefone vibrando no topo da conversa abre a confirmação “Chamar atenção”. O servidor registra uma mensagem de tipo `nudge`, valida os participantes, aceita repetição do mesmo UUID sem duplicar e limita a uma chamada a cada 10 segundos por remetente/conversa e 20 por hora por remetente. O FCM leva um evento próprio com validade máxima de 60 segundos; chamadas antigas continuam no histórico sem tocar ao reconectar. O destinatário ouve `nudge.mp3`, fornecido pelo usuário, e o conteúdo do Falai em primeiro plano treme por 420 ms, sem movimentar telas de outros apps. A deduplicação impede repetir som/animação pelo mesmo evento. O recurso respeita o bloqueio de notificações/canal e depende do volume de alarme e das restrições do Android. Ambos os aparelhos precisam da versão nova para som e animação específicos.

Após remover os contornos, as margens laterais das telas foram reduzidas para 8dp, sem o recuo extra de 4dp no conteúdo; listas usam 4dp de folga interna e o título acompanha o novo alinhamento. Insets de barras, teclado e recortes continuam sendo respeitados.

A aparência acompanha automaticamente o tema claro/escuro do aparelho, com as paletas correspondentes do Alertou. O cabeçalho respeita a barra de status, inclusive ao trocar de aba, e a lista de conversas mostra a data e a hora da última mensagem.

Todas as telas usam o mesmo papel de parede com desenhos vetoriais discretos, fundo bege no modo claro e azul-escuro no modo escuro, incluindo títulos e navegação. Não há contorno externo dos cards nem linhas divisórias entre os itens. Na lista, a prévia e a data/hora ficam na mesma linha; o espaço abaixo do título foi reduzido em 8dp.

## Arquitetura gratuita

- **Firebase Authentication / Google**: identifica a conta sem SMS.
- **Firestore Standard / Spark**: guarda perfis e conversas e fornece as atualizações em tempo real.
- **Firebase Cloud Messaging (FCM)**: entrega notificações com o app em segundo plano ou fechado normalmente.
- **Cloudflare Workers Free**: valida o token Firebase, executa as operações do servidor e dispara o FCM. Substitui completamente as Cloud Functions; não exige Blaze.

Não há Firebase Storage, envio de mídia nas conversas, SMS nem código implantável de Cloud Functions neste projeto. Fotos de perfil são miniaturas no Firestore. O Firebase permanece no Spark e o Worker no Free. As cotas desses planos continuam se aplicando; esgotá-las pode interromper o serviço. Não existe garantia de disponibilidade ou uso ilimitado.

## Configuração usada

- Pacote: `br.com.falai`.
- Projeto Firebase: `falai-4d04c`.
- Firestore: `(default)`, Standard, `southamerica-east1`.
- Worker: `https://falai-notificacoes.robraym-studio.workers.dev`.
- JSON do Android: `app/google-services.json`, ignorado no Git.
- Variável pública do Worker: `FIREBASE_PROJECT_ID`.
- Segredo do Worker: `FIREBASE_SERVICE_ACCOUNT`, com o JSON da conta de serviço `falai-worker`. A chave privada nunca entra no APK, no repositório ou na resposta da API.
- Papéis da conta de serviço: `roles/firebasecloudmessaging.admin` e `roles/datastore.user`.

Google Authentication, SHA-1 da chave existente e o JSON com o cliente OAuth Web foram configurados pelo responsável pelo app. O release preserva essa chave local para atualizar as instalações existentes; o certificado continua sendo o Android Debug original. A variante release desativa depuração e usa R8. Uma nova identidade de assinatura exige planejar a migração e cadastrar o novo certificado no Firebase.

## Fluxo do aplicativo

Quem instala apenas entra com Google, confirma o nome e escolhe se autoriza agenda e notificações. Não há configuração técnica para o usuário final.

Em Conversas, o botão flutuante verde abre a tela de seleção de contato; escolher alguém inicia ou reabre a conversa e volta diretamente à lista ao sair do chat. Não há botão textual “Encontrar contatos”. O cabeçalho segue as medidas do Alertou, e a navegação tem ícones alinhados com seus títulos. Emoji, campo de texto e envio ficam na mesma linha, com o campo crescendo até cinco linhas.

**A agenda é cruzada pelos e-mails, não pelos números de telefone.** O e-mail salvo no contato precisa corresponder à conta Google usada no Falai. Contatos com apenas telefone precisam ter esse e-mail adicionado na agenda. Apenas e-mails são enviados na descoberta; nomes da agenda permanecem no aparelho. Não há botão de busca manual por e-mail. A permissão de leitura da agenda é necessária para a descoberta automática.

Os resultados ficam em memória por dez minutos; ao abrir a aba após esse prazo, a agenda é consultada novamente. Alterações na agenda invalidam esse cache automaticamente. Não há botão de atualização. Há um limite de 3.000 e-mails por consulta e lotes de 100. A contagem no cabeçalho é de pessoas encontradas no Falai, não o total bruto de contatos do aparelho.

O ícone no cabeçalho abre **Perfil**, com foto, nome editável e e-mail Google somente para leitura. Em **Ajustes**, ficam Cor do aplicativo (seis cores), Tamanho dos textos (70% a 150%), Sons das mensagens e Sair da conta, como opções diretas com fontes, ícones e recuos padronizados. O seletor de cores segue o Alertou, com amostras circulares, duas colunas, destaque da escolha e prévia; a tela aplica a nova aparência ao fechar. A contagem no cabeçalho de Contatos usa o mesmo selo arredondado do status nas conversas. O tema claro/escuro continua seguindo o aparelho. A pesquisa flutuante reutiliza o controlador do Alertou: arraste, posição relativa salva, expansão, teclado, recolhimento ao tocar fora/voltar e filtro sem diferença de acentos. A aba selecionada tem um destaque translúcido arredondado de 56 × 38dp atrás do ícone e título em negrito; as outras abas reservam o mesmo espaço.

O Perfil também oferece **Recado**, uma frase editável de até 139 unidades UTF-16, com contador. Salvar vazio remove o recado. Ele aparece em tempo real abaixo do nome na lista de contatos e no painel aberto ao tocar no nome/foto do chat. Apenas a frase e sua data de alteração ficam na coleção compartilhada `profileAbout`; o e-mail e os demais dados privados não são expostos. Usuários autenticados podem ler um recado individual, mas não listar a coleção nem gravá-la diretamente. Há limite de 20 alterações por usuário/hora.

As fotos são recortadas ao centro, orientadas, reduzidas a 192 × 192 e comprimidas em JPEG de até 16 KiB. O servidor valida tamanho e dimensões (máximo 256 × 256), salva somente na conta autenticada e não permite listagem da coleção. Fotos de perfil podem ser lidas por usuários autenticados e aparecem em tempo real nos avatares; os perfis privados continuam restritos ao titular. Não se usa Storage ou link público externo.

A lista de conversas preserva os documentos em um ViewModel ao trocar de tela e não troca dados existentes por um snapshot inicial vazio de cache. Os checks aparecem antes da prévia apenas para mensagens próprias. As listas usam linhas compactas sem cards por usuário.

Segurar uma mensagem própria abre editar/apagar para todos/apagar para mim/cancelar. Edições mantêm criação e recibos e mostram indicação de edição. Apagar para todos remove o texto, deixa um marcador e tenta cancelar o aviso nos aparelhos por um evento FCM. Apagar para mim oculta apenas para aquela conta. Excluir conversa na lista registra um corte de histórico por usuário; não elimina o histórico do outro participante. Uma nova mensagem faz a conversa reaparecer. Essas ocultações são de apresentação, não apagamento físico dos documentos; apagamento para todos remove o conteúdo textual do documento no servidor.

## Envio e notificações

1. O Android manda o texto e um UUID estável ao Worker com um ID token Firebase.
2. O servidor verifica assinatura, projeto, validade, provedor Google e e-mail confirmado. Aplica limites por usuário; não aceita UID ou destinatário declarados pelo cliente como autorização.
3. Uma transação no Firestore grava a mensagem, o resumo da conversa e um aviso na `notificationOutbox`.
4. O Worker tenta enviar imediatamente pelo FCM. O Android não precisa ficar aberto para o processamento do servidor continuar.
5. Um Cron Trigger a cada minuto retoma avisos pendentes, com lease, espera progressiva e registro dos dispositivos já processados. A rotina não faz uma nova cópia da mensagem.

"Enviada" significa armazenada no servidor, não lida ou recebida pelo aparelho. Uma tentativa repetida com o mesmo UUID não duplica a mensagem. Push tem entrega pelo menos uma tentativa com retomadas; não é uma garantia de exatamente uma entrega no aparelho. Se houver falha entre o FCM aceitar um aviso e o registro da confirmação, ele pode ser reenviado. O mesmo identificador de notificação ajuda a evitar cartões duplicados.

As notificações mostram o remetente e o texto, com expansão. Textos longos têm prévia limitada a 1.200 bytes UTF-8 mais reticências para respeitar o limite do FCM; o texto completo permanece na conversa. A visibilidade na tela bloqueada continua sujeita à privacidade do Android. Tokens FCM ficam em coleção privada. Rotação/registro de token é retomado pelo WorkManager se faltar conexão; o job fica vinculado à conta e é cancelado na saída. Cada conta aceita até 20 instalações ativas no registro do servidor; registros com mais de 60 dias podem ser removidos na próxima atualização.

Mensagens próprias exibem um check cinza (`#8696A0`) após gravação no servidor, dois cinza quando o destinatário confirma recebimento pelo push ou pela consulta da conversa e dois azuis (`#53BDEB`) após exibição na conversa em primeiro plano e com foco. Confirmações são persistidas pelo WorkManager e enviadas em lotes de até 50; o servidor aceita apenas participantes, ignora confirmações do próprio remetente e mantém datas sem regressão. Aceitação pelo FCM não é confirmação de entrega. Aparelhos com versão antiga ainda não enviam confirmações.

O som padrão é o arquivo `icq_uh_oh.mp3`, incluído no app. Como no Alertou, a reprodução usa `USAGE_ALARM`, pelo volume de alarme, inclusive no silencioso/vibração. O canal não toca um segundo som. O FCM envia dados com prioridade alta para o serviço Android publicar o aviso e reproduzir o áudio também em segundo plano. Não há alteração automática do volume ou do Não perturbe. Notificações bloqueadas ou o canal desativado impedem a reprodução; o volume de alarme em zero, o Não perturbe e restrições do aparelho podem silenciá-la. A nova versão Android deve estar instalada para esse protocolo de recebimento.

As mensagens usam `MessagingStyle`, categoria de mensagem e vibração no canal `messages_alerts_v2`, para que o alerta também seja representado no sistema e possa ser encaminhado ao relógio. A importância do canal antigo é preservada na migração, inclusive se estiver bloqueado. O áudio continua separado para preservar o toque escolhido sem duplicação. No S23 Ultra foi constatado que o canal antigo tinha importância 4, som nulo e vibração desativada. A alteração trata uma causa provável do recebimento sem alerta no Galaxy Watch; o acendimento da tela ainda exige teste no relógio e não é garantido pela API do celular.

Em Ajustes → Sons das mensagens, o seletor segue o Alertou: personalizados separados, opções incluídas em duas colunas, seleção imediata, botão “+”, remoção com confirmação e barra de volume da prévia. Há oito opções ICQ (original, suave, agudo, grave, rápido, calmo, brilhante e encorpado) e dez toques curtos originais (pop, duplo, gota, ping cristalino, sino leve, estalo, bolha, sinal digital, subida e descida), sem copiar gravações do WhatsApp. O volume escolhido na barra fica salvo no aparelho e vale para a prévia, as mensagens recebidas e o Chamar atenção. A prévia e os avisos usam o mesmo áudio de alarme, sem alterar o volume global do Android. Arquivos personalizados compatíveis de até 10 MB são validados e copiados para o armazenamento privado; apagar o original não afeta a cópia e remover a cópia não apaga o original. A seleção é local ao aparelho. Os dez WAV são reproduzíveis com `node scripts/generate-message-sounds.cjs`.

O ícone mantém a base verde do Alertou, com contorno, sombra e relevo no símbolo de conversa/F. Os ícones adaptativos continuam separados em fundo e primeiro plano; o fallback antigo tem cantos transparentes.

Sem rede, com avisos desativados, após "Forçar parada" ou sob restrições do Android, notificações podem atrasar ou não aparecer. As mensagens armazenadas continuam disponíveis quando a pessoa voltar ao app. A fila melhora a retomada; não elimina os limites do sistema, dos provedores ou das cotas gratuitas.

## Proteção e limites

- Regras do Firestore permitem leitura de conversas somente aos participantes autenticados por Google e do perfil privado somente ao titular. Miniaturas de perfil podem ser lidas por usuários autenticados, sem listagem da coleção.
- Clientes não podem escrever diretamente em nenhuma coleção. Diretório, dispositivos, quotas e fila são acessíveis apenas pelo servidor.
- O diretório usa hash do e-mail como chave privada de busca. Hash não equivale a anonimização.
- Cache das conversas somente em memória; backup/transferência automática Android desativados.
- Não há criptografia de ponta a ponta nesta versão.
- Até 4.000 unidades UTF-16 por mensagem. Histórico em lotes de 50 e até 100 conversas recentes na lista.
- Quotas por usuário/hora: 600 envios/tentativas, 6.000 e-mails consultados, 100 aberturas de conversa, 20 alterações de perfil e 120 registros de dispositivo.
- Foto: 20 alterações/hora. Edição/exclusão de mensagens: 600 ações/hora. Exclusão de conversa: 100 ações/hora. Confirmações: até 12.000 IDs/hora.
- App Check permanece disponível no Android (debug provider em debug e Play Integrity em release), mas ainda não é exigido pelo Worker. Ativar enforcement só após cadastrar e testar os ambientes; autenticação Google, autorização e quotas já são exigidas no servidor.
- Não há grupos, chamadas, mídia, bloqueio/denúncia, exclusão de conta ou publicação em loja. São pendências de produto para uma distribuição pública.

## Desenvolvimento e validação

JBR/JDK compatível com AGP 8.10.1 e Gradle 8.11.1. SDK 36 e mínimo Android 7 (API 24).

```powershell
# Compilação Java/recursos e análise, sem gerar APK nem executar em Android.
.\gradlew.bat :app:compileDebugJavaWithJavac :app:compileReleaseJavaWithJavac :app:lintDebug

# Testes do Worker (JWT, validações, protocolo Firestore).
npm.cmd --prefix worker ci
npm.cmd --prefix worker test

# Regras, transações e retomada da fila com banco local fictício.
npx.cmd --yes firebase-tools@14.22.0 emulators:exec --only firestore --project demo-falai "npm --prefix worker run test:integration"

# Preparação local do pacote Worker, sem publicação.
npx.cmd --yes --package=node@22.16.0 --package=wrangler@4.50.0 wrangler deploy --dry-run --config worker/wrangler.jsonc
```

A conta de serviço não é usada pelos testes: o emulador usa o projeto fictício `demo-falai`. Os testes de fila usam um envio FCM falso e não entregam notificações a ninguém.

## Publicação

```powershell
# Projeto Firebase explícito; somente regras e índices, sem Functions.
npx.cmd --yes firebase-tools@14.22.0 deploy --only firestore:rules,firestore:indexes --project falai-4d04c

# Worker existente, preservando a variável e o segredo cadastrados no painel.
npx.cmd --yes --package=node@22.16.0 --package=wrangler@4.50.0 wrangler deploy --config worker/wrangler.jsonc
```

O endpoint público `GET /health` verifica OAuth, leitura do Firestore e `validateOnly` do FCM. Não envia notificações e não retorna chaves ou tokens. O resultado saudável é `{ "service": "Falai", "version": "falai-worker-1", "database": "ok", "fcmValidation": "ok" }`. A verificação é armazenada em memória por cinco minutos por instância para reduzir chamadas.

A rotina Cron pode demorar alguns minutos para propagar após a publicação. O envio imediato usa o Worker da requisição e não espera o Cron.

### Atualizações do APK

#### Publicar pelo Android Studio (Windows)

Após sincronizar o Gradle, selecione **Publicar atualização** na lista de configurações ao lado do botão Executar e execute. Alternativamente, use **Gradle → app → Tasks → publicacao → publicarAtualizacao**. Essa ação publica uma atualização real no GitHub Releases.

A tarefa verifica o login existente do Git Credential Manager e a permissão de escrita, gera `app/build/outputs/apk/release/Falai.apk`, lê a versão/código de dentro do APK, confere os metadados e cria a tag automaticamente. Recusa APK debug e certificado diferente do já distribuído. O release mantém a chave local original para permitir atualizar as instalações existentes. Envia o arquivo como `falai.apk` para manter compatibilidade com os apps antigos, embora o arquivo local se chame `Falai.apk`. Primeiro cria um rascunho; só marca a Release como mais recente depois de confirmar o upload. Uma falha deixa o rascunho para conferência e não substitui releases existentes. O commit de referência precisa existir no GitHub; a tarefa não faz commit/push do código. Alterações locais não commitadas podem integrar o APK.

Não salva credenciais no projeto. Para conferir apenas o acesso, execute **verificarLoginPublicacao**. Em outro computador, autentique o Git Credential Manager com uma conta que possa escrever no repositório e use o mesmo certificado da instalação existente. O arquivo `app/google-services.json` também precisa estar presente.

As versões públicas usam somente dois números separados por ponto: `1.2`, `1.3`, `2.0`. O `versionCode` continua independente e crescente para permitir atualizar os APKs já instalados.

### Novidades e histórico de versões

A partir da versão 2.1, as novidades aparecem na primeira abertura da versão e continuam disponíveis em **Configurações → Histórico de versões**, mesmo sem internet. Após fechar a apresentação, ela não se repete em cada abertura ou recompilação da mesma versão pública.

O registro é `app/src/main/assets/release-history.json`: adicione uma entrada por versão, com data, categorias e alterações, preservando as anteriores. Esse arquivo integra o APK e também fornece o texto da publicação no GitHub Releases. A tarefa `publicarAtualizacao` recusa publicar uma versão sem sua entrada correspondente. O histórico inclui as versões antigas desde a 1.0, reconstruídas a partir dos commits, das versões no Gradle e das tags/publicações do GitHub. Recompilações com o mesmo número público ficam agrupadas. Os números antigos 1.2.x são preservados; datas em intervalo indicam uma série de compilações. Os campos sourceCommits e sourceTags guardam as referências usadas na reconstrução, sem aparecer na interface.

O repositório atual é `robraym/falai`. APKs antigos consultavam `robraym/falei` com redirecionamentos desativados; como a API antiga agora retorna HTTP 301, precisam receber uma atualização manual para migrar o endereço. Instale o novo APK sobre o anterior, preservando a assinatura. Downloads já iniciados no endereço antigo continuam sendo aceitos pelo aplicativo atualizado.

A atualização abre em tela inteira, com Falai centralizado, brilho suave na cor configurada e ação principal na parte inferior. Versão, estado e progresso aparecem sem cartões internos. Respeita o tema claro/escuro e a cor escolhida no aplicativo.

Em **Ajustes → Atualização do aplicativo → Verificar atualização**, o app consulta a última versão estável no GitHub Releases. Encontrando atualização, esse mesmo toque inicia o download, valida o APK e abre o instalador automaticamente enquanto o Falai continua visível. Não há uma segunda confirmação de baixar/instalar no aplicativo. A partir da versão 1.2.4, compara o horário de geração registrado no APK, mesmo que o nome da versão continue igual. O Gradle gera o `versionCode` automaticamente a partir do horário UTC do build. O download ocorre pelo gerenciador do Android, com progresso, cancelamento e nova tentativa. Fechar a tela ou sair do app mantém o download e interrompe a abertura automática do instalador; ao retornar, é possível retomar a instalação explicitamente. Se a autorização por origem ainda não foi concedida, abre diretamente a tela do Android e continua ao retornar autorizado. A confirmação final de instalar e as verificações de segurança permanecem no Android. Não é aberto um navegador.

O tamanho precisa corresponder ao asset publicado; quando fornecido pelo GitHub, o SHA-256 também é conferido. O APK é copiado para armazenamento interno privado e verificado quanto a pacote, nome/código da versão e certificado compatível com o instalado, incluindo rotação comprovada no Android compatível. Somente essa cópia verificada recebe URI temporária de leitura para o instalador. Não há permissão de armazenamento ampla. Na primeira instalação pelo Falai, o Android 8 ou superior pode exigir autorização para essa origem; o fluxo volta à instalação ao retornar autorizado. O Android pede a confirmação final. Arquivos cancelados ou de uma atualização já instalada são removidos do armazenamento de atualização, sem apagar conversas/configurações.

Para distribuir, assine o APK com o mesmo certificado da versão instalada pelos destinatários. Leia o `versionName` e o `versionCode` do APK já gerado e use a tag `v<versionName>-apk.<versionCode>` na release de `robraym/falai`. Anexe o arquivo com o nome `falai.apk` e marque a release como a mais recente. Versões anteriores à mudança identificam a primeira atualização pelo código maior.

Compilação e testes locais não confirmam aparência, login Google no aparelho ou entrega real com o app fechado. Esse teste final exige autorização para usar os aparelhos.

Ao receber Chamar atenção, Fernando Pessoa reage com um emoji e envia uma resposta curta automática, sem usar a IA nem suas cotas diárias. O chamado entra numa fila persistente. Após uma pausa variável, o bot reage e mostra digitação por um tempo proporcional à resposta. Tentativas repetidas não duplicam a resposta; apagar o chamado ou limpar a conversa durante a espera cancela a resposta. O prazo das mensagens temporárias é respeitado.

Fernando Pessoa envia um único Chamar atenção após cerca de 5 minutos sem resposta à última mensagem dele (processamento a cada minuto). Uma nova mensagem dele reinicia o prazo; uma resposta ou interação da pessoa cancela o lembrete. Apenas visualizar não cancela. Mensagens apagadas, vencidas ou ocultadas, conversas limpas e arquivadas não disparam o chamado. O envio usa o som e a animação já existentes, sem consumir a cota de IA.
