# Duora em inglês e português: desenho

Estado: aprovado pelo dono em 2026-12-12.

## Objetivo

O público-alvo é estrangeiro, e o Duora só existe em português. O site passa a funcionar inteiro em inglês e em português, e a fila só junta pessoas que falam um idioma em comum, porque o encontro é por voz.

**Pronto quando:** uma pessoa com o navegador em inglês se cadastra, verifica a idade, entra na fila, conversa e recebe e-mails e avisos sem ver um texto em português; o mesmo vale em português; e duas pessoas sem idioma em comum nunca são pareadas.

**Fora desta etapa:** documentos estrangeiros na verificação de idade (datas como 12/31/1990), fuso de cada pessoa, um terceiro idioma, tradução automática do chat, endereços das páginas em inglês e o painel de administração, que fica em português.

## Como o idioma é escolhido

1. A escolha da pessoa, feita no seletor "English / Português" do rodapé e de Minha conta.
2. Sem escolha, o idioma do navegador: português se for a primeira opção entre os dois.
3. Em qualquer outro caso, inglês.

A escolha fica num cookie funcional `idioma` (`en` ou `pt`, `SameSite=Lax`, 1 ano), lido pelo site e pelo servidor. Com sessão, também é gravada em `conta.idioma`, usada em e-mails e avisos. Ao entrar em outro aparelho, vale o idioma da conta, a menos que aquele aparelho já tenha uma escolha.

Trocar de idioma recarrega a página. Por isso o seletor não aparece na fila nem no encontro.

## Abordagens consideradas para os textos do site

| | Vantagem | Desvantagem |
|---|---|---|
| **A. Catálogo próprio em TypeScript (escolhida)** | Sem dependência; texto faltando em um idioma não compila; mantém os objetos e as funções de texto que já existem | Nós mantemos o módulo (pequeno) |
| B. i18next + react-i18next | A mais conhecida; bom suporte a ferramentas de tradução | Cerca de 26 KB em gzip, e o JavaScript inicial só tem cerca de 8,5 KB livres até o teto de 100 KB; reescreve todos os textos como chaves |
| C. Paraglide | Leve e com tipos; também recarrega a página ao trocar | Gerador de código a mais no build; move todos os textos para JSON |

## Site

- `frontend/src/idioma/`: `idiomaDaPagina` (resolvido uma vez, na carga), `emIdioma({ pt, en })`, `localeDe` para datas e números. `emIdioma` exige que os dois idiomas tenham as mesmas chaves e assinaturas.
- Textos soltos nos componentes vão para o `textos.ts` da tela. Nomes de campos, leitores de tela e títulos de aba também são traduzidos.
- `<html lang>` acompanha o idioma. Datas usam `Intl` com o idioma da página.
- O detector da prova de vida (Amplify) e o Turnstile recebem o mesmo idioma.
- Cenários: `cenario.json` continua em português, e cada cenário ganha `textos.en.json` só com os textos. Um teste garante as mesmas chaves. As frases são escritas inteiras em cada idioma, sem montar artigo + nome em inglês.
- O teto do JavaScript inicial continua em 100 KB. Se os dois idiomas não couberem, o catálogo inicial em inglês vira um chunk próprio.

## Servidor

- Um resolvedor de idioma: cookie `idioma`, depois `Accept-Language`, depois inglês.
- Erros: os enums `Codigo*` e os demais pontos guardam o texto em português, como hoje. `idioma/mensagens.en.json` leva cada frase em português à sua versão em inglês, e a troca acontece num ponto só, na saída da resposta. Um teste percorre todos os enums, e nos testes uma frase sem tradução derruba a resposta; em produção ela sai em português e vira um aviso no log. Ficam de fora as recusas dos filtros de origem e de host: só um pedido forjado ou de outro site as recebe.
- E-mails: um texto por idioma. Com conta, vale `conta.idioma`; o link de entrada usa o idioma do pedido. O alerta da fila de moderação, que vai para o dono, fica em português.
- Push: o payload continua sem dado pessoal e ganha só o idioma; o texto segue no service worker.
- Textos legais: `legal/en/*.md`, com a mesma versão do português; versões diferentes derrubam o boot. O aceite grava o SHA-256 do texto que a pessoa leu, como já faz, e isso identifica o idioma.

## Idiomas falados e fila

- O perfil ganha "Idiomas que você fala": inglês, português ou os dois, com ao menos um. O idioma do site vem marcado.
- `Compatibilidade.compativeis` passa a exigir um idioma em comum. O convite privado não exige, porque a pessoa escolheu quem convidar.
- O cartão de perfil mostra os idiomas falados.
- Idioma do site e idioma falado são coisas separadas: dá para usar o site em inglês e falar os dois.

## Banco (compatível com a versão anterior durante o deploy)

- `V144`: `conta.idioma text not null default 'pt'`, com `check (idioma in ('pt','en'))`.
- `V145`: `perfil.fala_ingles boolean not null default false` e `perfil.fala_portugues boolean not null default true`, com `check (fala_ingles or fala_portugues)`.
- As contas que já existem ficam com o português. Voltar atrás é ignorar as colunas.

## Tom do inglês

Reescrever, não traduzir ao pé da letra: frases curtas, calmas e diretas, em inglês americano. Glossário inicial: encontro = *hangout* (serve para amizade e namoro; *date* só quando a intenção é namoro), fila = *queue*, convite = *invite*, denunciar = *report*, O Terraço Estrelado = *The Starlit Terrace*, O Pôr do Sol Vermelho = *The Red Sunset*.

## Testes

- Os testes atuais continuam em português, com o idioma fixado no Vitest e no Playwright (os dois usam inglês americano por padrão).
- Novos: escolha do idioma, paridade dos catálogos, mensagens de erro em inglês, e-mails nos dois idiomas, pareamento por idioma e o limite do JavaScript inicial.
- Ponta a ponta em inglês: cadastro até o encontro com voz, com uma busca por textos em português nas telas visitadas.
- Referências visuais em inglês só para as telas em que o texto muda o layout.

## Entrega

Cada PR vai para produção ao ser mesclado. Até o último, o inglês só aparece com o cookie posto à mão.

1. **Base:** módulo de idioma, resolvedor no servidor, `conta.idioma`, mensagens de erro.
2. **Textos:** telas, encontro, voz, cenários, e-mails, push e páginas legais.
3. **Fila e abertura:** idiomas falados, pareamento, seletor, detecção pelo navegador e jornadas em inglês.
