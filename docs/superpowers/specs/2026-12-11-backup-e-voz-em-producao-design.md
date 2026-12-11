# Backup a cada 6 horas e voz em produção (Fases 2 e 3 do piloto aberto)

Data: 2026-12-11. Base: `main` em `7fc343589`, com o PR 12 (porta do visitante) a caminho.

## Intenção

Antes de abrir o cadastro para desconhecidos, o Duora precisa de duas coisas que hoje não existem:

1. **Não perder dados.** O banco só entra no backup geral da VPS, uma vez por dia, e nunca foi provado que ele volta. Alvo: perder no máximo 6 horas e ter, toda semana, uma prova de que a cópia restaura.
2. **Conversar por voz sem expor ninguém.** A voz está desligada em produção. Quem conversa no Duora não se conhece, então uma pessoa nunca pode descobrir o IP da outra.

## Objetivos, fora do escopo e o que seria falhar

**Objetivos**
- Backup do banco e das imagens a cada 6 horas no Backblaze B2, num repositório só do Duora, guardado por 30 dias.
- Teste de restauração todo domingo de madrugada, a partir do B2.
- Aviso no Slack da VPS quando o backup ou o teste falhar.
- Voz ligada em produção, com todo o áudio passando pelo Cloudflare.
- A tela diz em que pé está a chamada: conectando, reconectando, fora do ar, encerrada.
- O dono roda um comando, uma vez, e nenhum segredo aparece na tela, no chat ou no Git.

**Fora do escopo**: backup contínuo de WAL, segunda região, painel de monitoramento, vídeo, chamada em grupo, gravação, limite de duração da chamada, mudança de schema, redesenho da tela de voz, abrir o cadastro (Fase 4).

**Seria falhar, mesmo funcionando**
- Um IP de participante chegar ao outro, inclusive num campo auxiliar da sinalização ou por uma aba antiga.
- Ligar direto, sem relay, quando o Cloudflare cair.
- Um teste de restauração que dá alarme falso e ensina a ignorar o aviso.
- Mexer no backup geral da VPS, no Traefik global ou nos outros projetos.
- Um segredo em log, argumento de processo ou variável do Coolify.

## Como é hoje

- `infra/backup/{backup.sh,drill.sh,lib.sh}` funcionam e têm teste com restic 0.16 e PostgreSQL 18 na CI, mas não estão instalados na VPS.
- O manifesto conta linhas **antes** do `pg_dump`, em outra transação. O drill exige contagens iguais: um cadastro entre os dois momentos vira falha falsa.
- A credencial TURN vem do Coturn (HMAC local) e é gerada **dentro** da transação que trava as contas. Com TURN desligado a resposta é vazia e o navegador liga direto, expondo o IP.
- `drill.sh` tem mais dois alarmes falsos possíveis: aceita o PostgreSQL temporário da inicialização e junta o último banco com os últimos arquivos, que descasam depois de uma falha parcial. Diretório de imagens ausente é ignorado em silêncio.
- O bucket do B2 guarda versões: o que o restic apaga vira arquivo escondido e continua lá. Hoje há 7 snapshots assim, e a chave da VPS não lê nem muda a regra de ciclo de vida.
- O navegador não usa `iceTransportPolicy`. O servidor repassa os candidatos ICE como chegam.
- Depois que a chamada conecta, `useChamadaDeVoz` ignora qualquer queda (`tentativaFinalizada`): o áudio morre em silêncio. Há backoff e quatro tentativas, só que apenas antes da primeira conexão.
- O banco tem 11 MB e não há imagens. O contêiner se chama `zmskubp2tem2qbbdwzxgomdx` (`postgres:18-alpine`, usuário `postgres`, banco `duora`).

## Abordagens consideradas

As escolhas marcadas **[dono]** foram feitas no questionário de 2026-12-11.

| Tema | Escolhida | Alternativas e por que não |
|---|---|---|
| Destino do backup | **[dono]** Mesmo bucket B2, repositório só do Duora, senha própria | Aumentar o backup geral: ele demora, trava o repositório e mistura projetos. Conta B2 nova: mais uma credencial para o dono guardar |
| Retenção | **[dono]** 30 dias: tudo das últimas 48 h e 1 por dia até 30 dias | 8 semanas (padrão atual do script): guarda dado excluído por mais tempo |
| Consistência do manifesto | Contagens e `pg_dump` no mesmo snapshot do PostgreSQL | Tolerar diferença: deixaria passar perda real. Parar o app: desnecessário |
| Relay de áudio | **[dono]** Cloudflare Realtime TURN, sempre | Coturn na VPS: abre portas numa máquina compartilhada e gasta a banda dela. Ligação direta com TURN de reserva: expõe o IP |
| Onde garantir "só relay" | Navegador **e** servidor | Só no navegador: uma aba aberta antes do deploy ainda mandaria o IP |
| Entrega dos segredos | **[dono]** Um comando que grava na VPS; o app lê de um diretório montado | Variáveis do Coolify: exigem colar segredo no painel, o que ninguém quer fazer |
| Chamada longa | Credencial de 4 h e reconexão automática | Renovar a cada poucos minutos: mais código e mais cota, e a reconexão já é necessária |

## Desenho: backup (PR A)

**Execução.** Um repositório restic só, no B2, sem cópia local extra (a geral já tem uma). `RESTIC_REPOSITORY` é o endereço do repositório geral com o sufixo `-duora`. As chaves do B2 vêm de `/etc/vps-backup/restic.env`, que continua sendo o único lugar delas; `/etc/duora/backup/backup.env` (0600) sobrepõe repositório, arquivo de senha, cache próprio em `/var/cache/duora-restic`, contêiner, usuário, banco, diretório das imagens e imagem do drill (`postgres:18-alpine`).

**Agenda (America/Sao_Paulo).** `duora-backup.timer`: 02:10, 08:10, 14:10 e 20:10, com `Persistent=true`. `duora-teste-restauracao.timer`: domingo, 04:30. Longe do backup geral (00:30) e do KairyaQuest (a cada 6 h, aos 37 min). Um `flock` impede que backup e teste rodem juntos.

**Limites.** As unidades copiam o padrão da VPS: `oneshot`, `Nice`, E/S ociosa, `MemoryMax`, `CPUQuota`, `ProtectSystem=strict`, `PrivateTmp`, `NoNewPrivileges`, `TimeoutStartSec` e `Slice=production.slice`.

**Consistência.** Cada execução gera **um** snapshot restic, com dump, manifesto e imagens juntos (tag `duora`): ou entra tudo, ou nada. Uma sessão `REPEATABLE READ READ ONLY` exporta o snapshot, conta as linhas e chama `pg_dump --snapshot`. Falha do `pg_dump` ou diretório de imagens ausente falha o backup.

**Retenção.** `--keep-within 48h --keep-within-daily 30d`, agrupada por host e tag, com `--prune`. Para o dado sumir de verdade, o bucket precisa de regra de ciclo de vida, por prefixo: em `restic-duora/`, apagar 1 dia depois de escondido; em `restic/` (backup geral), 7 dias. Ela só alcança o que o restic já descartou.

**Teste semanal.** É o `drill.sh` de hoje e mais uma conferência: o manifesto mais novo não pode ter mais de 8 horas. É isso que denuncia um timer parado, que sozinho nunca falharia. O PostgreSQL descartável é conferido por TCP e tem limite próprio de memória e CPU, porque os limites do systemd não alcançam contêineres. Este timer não é `Persistent`: depois de um reinício, rodaria antes do backup e reprovaria à toa.

**Aviso.** `OnFailure=` chama uma unidade que publica uma linha no canal que a VPS já usa, com o nome da unidade e o comando para ver o log. O token vem de onde o aviso geral já lê (`/etc/kvm8-watchdog/slack.env`). Sem dado pessoal, sem trecho de log.

**Instalação.** `infra/backup/instalar.sh` roda como root na VPS: copia scripts e unidades para `/opt/duora/backup` e `/etc/systemd/system`, gera a senha do repositório se não houver, faz `restic init` se não houver, e habilita os timers. Rodar de novo só atualiza e nunca troca a senha. Eu copio a senha para `~/Documents/vps-nova/Duora Secrets/` sem exibi-la; `/etc` já está no backup geral, então há uma terceira cópia cifrada.

## Desenho: voz (PR B)

### Servidor

**Configuração.** `duora.turn.provedor` = `nenhum` (padrão), `coturn` (dev e testes) ou `cloudflare`. Substitui `duora.turn.habilitado`. `duora.turn.somente-relay` é `false` por padrão e `true` em produção. Em produção, o provedor vem do mesmo diretório de segredos que a chave: sem os arquivos, é `nenhum` e o app sobe com a voz fora do ar. Os valores do Cloudflare são `duora.turn.cloudflare.chave-id` e `duora.turn.cloudflare.token`. Provedor sem os seus valores impede o boot, sem mostrar o valor.

**Regra.** Voz disponível = não exige relay, ou há provedor. Se não está disponível, ou se o Cloudflare não responde, a API devolve `503 VOZ_FORA_DO_AR` (código novo: `VOZ_INDISPONIVEL` já é o 409 de conta ocupada). Sem provedor, `abrir` recusa antes de tocar no aparelho da outra pessoa. Se o Cloudflare falhar depois de aceita, a chamada continua aberta, os dois veem "fora do ar" e podem tentar de novo (`retomar`) ou encerrar. Nunca há volta para a ligação direta.

**Emissão.** A transação autoriza e consome a cota; a chamada HTTP ao Cloudflare acontece **depois** do commit (conexão 3 s, leitura 5 s, sem nova tentativa). `POST https://rtc.live.cloudflare.com/v1/turn/keys/{id}/credentials/generate-ice-servers`, `ttl` 14400. Da resposta ficam só URLs `turn:`/`turns:` com usuário e credencial; resposta sem nenhuma conta como falha. Log só com status ou tipo do erro.

**Contrato.** `POST /api/voz/chamadas/{id}/credenciais` ganha `somenteRelay: boolean`. O resto fica igual.

**Sinalização sem IP.** Com `somente-relay`, o servidor, antes de publicar o sinal: descarta candidato cujo tipo não seja `relay`, em mensagem própria ou dentro do SDP (responde como sucesso); troca `raddr`/`rport` por `0.0.0.0`/`0`; e troca o endereço das linhas `c=` e `a=rtcp:` por `0.0.0.0`. O fim dos candidatos (`null`) passa. Sem `somente-relay`, nada muda.

**Segredos.** `application-prod.properties` importa `optional:configtree:/run/segredos/`. Arquivos ali vencem as variáveis do ambiente para as mesmas propriedades; sem eles, tudo continua como hoje e a voz fica indisponível. Por isso a ordem entre deploy, montagem e comando não quebra o boot.

### Tela

Visual atual mantido. Uma linha de estado no painel, com um ponto colorido e texto, anunciada por leitor de tela:

| Estado | Texto | Ação |
|---|---|---|
| Conectando | Conectando a voz… | Encerrar |
| Conectada | Voz conectada. | controles de hoje |
| Reconectando | A voz caiu. Reconectando… | Encerrar |
| De volta, com microfone antes ligado | A voz voltou. Ligue o microfone de novo para falar. | Ligar microfone |
| Fora do ar (503) | A voz está fora do ar agora. Vocês podem continuar pelo chat. | Tentar de novo, Encerrar |
| Não conectou | Não deu para conectar a voz. | Tentar de novo, Encerrar |
| Cota de credenciais (429) | a mensagem do servidor | Tentar de novo, Encerrar |
| Encerrada | Chamada encerrada. | Ligar por voz |
| Recusada ou sem resposta | A chamada não foi atendida. | Ligar por voz |

- Recusada e sem resposta têm o mesmo texto, para não expor a escolha da outra pessoa.
- Bloqueio, denúncia e saída (`cortarLocalmente`) não mostram "Chamada encerrada".
- `disconnected` mostra "reconectando" sem derrubar nada; se durar 5 s, ou virar `failed`, começa a reconexão.
- **Limite do par.** Cada retomada renegocia os dois lados, e hoje um reinicia a contagem do outro. Cada lado passa a iniciar no máximo 3 retomadas por queda; responder à do outro não gasta nem zera. O lado educado espera 3 s a mais e desiste se a retomada do outro chegar. A conta zera com 10 s de conexão estável ou com um toque em "Tentar de novo". Pior caso: 7 credenciais por queda, das 20 por hora.
- Sem internet por mais de 30 s, o servidor encerra a chamada (regra atual, mantida) e a tela diz "Chamada encerrada".
- O microfone **não** religa sozinho (ADR 0013, captura voluntária). Enquanto não há conexão, "Ligar microfone" fica inativo.
- `503` e `429` não entram no backoff.
- O ponto não é o único sinal, e a animação some com `prefers-reduced-motion`.

Referências no Mobbin: [Shopify, "Connecting" discreto e controles parados](https://mobbin.com/screens/8c850231-1343-4d87-99ed-24e58836d1ca), [Instagram, estado logo abaixo do nome](https://mobbin.com/screens/e1695fe2-796d-4fbc-816d-3e89514603ce) e [n8n, ponto com frase completa](https://mobbin.com/screens/41c514d6-fc70-472e-800d-6c5f20eeac24).

### Comando único

`infra/bin/preparar-segredos`, no Mac do dono: (1) confere o acesso à VPS antes de criar qualquer coisa; (2) pede o login no Cloudflare pelo navegador, com a CLI oficial `cf` em versão fixa e só as permissões necessárias (`calls.write`, `challenge-widgets.read` e a leitura da conta), e sai da conta no fim; (3) cria a chave TURN `duora-producao`; (4) lê a chave do site e o segredo do widget Turnstile "Duora"; (5) grava os arquivos em `/etc/duora/segredos` por SSH, pela entrada padrão. Se a chave TURN já estiver gravada, não cria outra. Se o login não alcançar o Turnstile, grava o TURN, avisa e termina com sucesso parcial. Chave do site e segredo do Turnstile são gravados juntos ou não são. Nunca imprime valor. O diretório é `0750 root:10001` e os arquivos `0640`: o app lê e não escreve.

### Textos e limpeza

- Política de privacidade: áudio das chamadas passa cifrado pelo Cloudflare, sem gravação, e por isso a outra pessoa não vê o IP; Backblaze entra como fornecedor (cópias cifradas, Estados Unidos); prazos dos backups (cerca de 30 dias nas cópias do Duora, cerca de 6 meses na cópia geral do servidor). Os textos dos dois PRs saem juntos neste, para mudar a versão uma vez só. O e-mail de mudança legal é disparado pelo admin; não faz parte do deploy.
- Saem `infra/coturn/turnserver.prod.conf.modelo`, `infra/bin/montar-coturn`, o teste dele e as portas 3478, 5349 e 49160–49359 do README. O Coturn local fica.
- ADR 0013 ganha uma emenda; `docs/api-voz.md`, `infra/README.md`, `README.md` e `.env.exemplo` acompanham.

## Produção: passos que dependem do ok do dono

1. Instalar o backup na VPS (arquivos, senha, repositório, timers), rodar um backup e um teste de restauração reais.
2. Provar o aviso do Slack uma vez, com uma mensagem marcada como teste.
3. Regra de ciclo de vida do bucket, no painel do Backblaze: o login é do dono. Sem ela, os prazos da política de privacidade não são verdade.
4. Criar `/etc/duora/segredos` e montá-lo em `/run/segredos` no app, pelo Coolify. Reinicia o app (cerca de 50 s fora do ar na última vez).
5. O dono roda o comando único.
6. O merge do PR B liga a voz (Q6: com o cadastro fechado) e o Turnstile real.

Voltar atrás: desabilitar os timers; apagar os três arquivos `duora.turn.*` de `/etc/duora/segredos` e reiniciar, o que deixa a voz "fora do ar" e o resto intacto.

## Como se prova

- **Backup:** teste na CI com escrita concorrente durante o dump (hoje falharia), retenção com datas simuladas, manifesto velho reprovado, instalador rodado duas vezes sem trocar a senha. Na VPS: backup e restauração reais.
- **Servidor:** contrato HTTP do Cloudflare com servidor simulado (201, 4xx, 5xx, timeout, só STUN, corpo inválido); chamada HTTP fora da transação; 503 sem tocar no outro aparelho; matriz de candidatos e SDP (IPv4, IPv6, mDNS, `srflx`, `prflx`, `relay`).
- **Tela:** `vitest` para cada linha da tabela, inclusive queda depois de conectada e os dois lados caindo juntos.
- **Ponta a ponta:** `VozTurnIT` com Coturn real e `somente-relay` vindo do servidor, sem forçar no script da página; verifica que nenhum sinal recebido contém IP fora do relay.
- **Produção:** chamada entre duas contas de teste do dono, com candidatos `relay` nos dois lados. O que não der para provar é dito.

## Riscos aceitos

- A chave do B2 é a mesma do backup geral: quem a tiver apaga os dois.
- Uma credencial emitida vale 4 h e pode ser usada fora da chamada. Contenção: 20 por hora por conta e cadastro fechado. Custo: 1.000 GB grátis por mês, depois US$ 0,05 por GB.
- Se o Cloudflare Realtime cair, não há voz.
- O login da CLI ainda não foi exercitado de verdade; os nomes das permissões vêm do código aberto dela.

## Fica com quem constrói

Nomes de classes, forma exata das unidades, escolha das cores entre os tokens existentes e a organização dos testes.
