// Avisos e instruções da sessão do terraço. `peca` e `lugar` vêm do cenário: a peça já com o artigo
// ("a manta", "the blanket"), e `local` é o "No terraço" dele em minúscula.

import { emIdioma } from "../idioma/idioma";

/** O que mudou na sala e a instrução da vez. */
export const NOVIDADE = emIdioma({
  pt: {
    tochasAcesas: "As tochas acenderam.",
    lanternasAcesas: "As lanternas acenderam.",
    entrou: (parceiro: string, local: string): string => `${parceiro} entrou ${local}.`,
    escolhamAsPrimeiras: "Escolham as primeiras peças.",
    aceitou: (parceiro: string): string => `${parceiro} aceitou. De volta à montagem.`,
    confirmacaoDesfeita: "A composição mudou e sua confirmação foi desfeita. Confirme de novo quando quiser.",
    confirmou: (parceiro: string): string => `${parceiro} confirmou esta composição.`,
    manteveANoite: (parceiro: string): string => `${parceiro} prefere manter esta noite.`,
    cancelouOPedido: (parceiro: string): string => `${parceiro} cancelou o pedido.`,
    noiteRevelada: "Vocês confirmaram. Olhem o céu.",
    sugeriu: (parceiro: string, peca: string, lugar: string): string => `${parceiro} sugeriu mover ${peca}: ${lugar}.`,
    voceSugeriu: (parceiro: string, peca: string, lugar: string): string =>
      `Você sugeriu que ${parceiro} mova ${peca}: ${lugar}.`,
  },
  en: {
    tochasAcesas: "The torches are lit.",
    lanternasAcesas: "The lanterns are lit.",
    entrou: (parceiro, local) => `${parceiro} joined you ${local}.`,
    escolhamAsPrimeiras: "Choose your first items.",
    aceitou: (parceiro) => `${parceiro} agreed. Back to setting up.`,
    confirmacaoDesfeita: "The scene changed, so your confirmation was undone. Confirm again whenever you're ready.",
    confirmou: (parceiro) => `${parceiro} confirmed this scene.`,
    manteveANoite: (parceiro) => `${parceiro} would rather keep tonight as it is.`,
    cancelouOPedido: (parceiro) => `${parceiro} canceled the request.`,
    noiteRevelada: "You both confirmed. Look up at the sky.",
    sugeriu: (parceiro, peca, lugar) => `${parceiro} suggested moving ${peca}: ${lugar}.`,
    voceSugeriu: (parceiro, peca, lugar) => `You suggested that ${parceiro} move ${peca}: ${lugar}.`,
  },
});

export const INSTRUCAO = emIdioma({
  pt: {
    escCancela: " Esc cancela.",
    enviando: "Enviando…",
    olhemParaCima: "Olhem para cima.",
    /** `nomeDaPeca` vai sem artigo e em minúscula: o possessivo do inglês dispensa o artigo. */
    ondeFicariaMelhor: (peca: string, _nomeDaPeca: string, parceiro: string): string =>
      `Escolha onde ${peca} de ${parceiro} ficaria melhor.`,
    ondeFica: (peca: string, zona: string): string => `Escolha onde ${peca} fica: ${zona}.`,
    esperandoConfirmar: (parceiro: string): string => `Esperando ${parceiro} confirmar a mesma composição.`,
    tudoNoLugar: "Tudo no lugar. Quando vocês confirmarem, o céu escurece.",
    escolhaAPrimeira: (local: string): string => `Escolha uma das suas peças e depois um lugar ${local}.`,
    escolhaASegunda: "Escolha sua segunda peça ou reorganize as que já colocou.",
  },
  en: {
    escCancela: " Press Esc to cancel.",
    enviando: "Sending…",
    olhemParaCima: "Look up.",
    ondeFicariaMelhor: (_peca, nomeDaPeca, parceiro) => `Choose a better spot for ${parceiro}'s ${nomeDaPeca}.`,
    ondeFica: (peca, zona) => `Choose where ${peca} goes: ${zona}.`,
    esperandoConfirmar: (parceiro) => `Waiting for ${parceiro} to confirm the same scene.`,
    tudoNoLugar: "Everything's in place. Once you both confirm, the sky goes dark.",
    escolhaAPrimeira: (local) => `Choose one of your items, then a spot ${local}.`,
    escolhaASegunda: "Choose your second item or rearrange the ones you've placed.",
  },
});

export const SESSAO = emIdioma({
  pt: {
    /** Abrir de novo o convite do próprio terraço enquanto ele espera a outra pessoa. */
    conviteProprio: "Este é o convite do seu terraço. Mande para a outra pessoa.",
    /** Abrir de novo o convite do próprio terraço depois que a outra pessoa entrou (já foi usado). */
    jaNesteTerraco: "Você já está neste terraço.",
    /**
     * Convite que a aba não conhece e não consegue resumir (sem Web Crypto): pode ser o desta sala, e a
     * troca o encerraria. Na dúvida, não há troca; a saída fica com quem decide sair.
     */
    conviteSemConferir:
      "Não deu para conferir este convite neste navegador. Se ele for de outro terraço, saia deste e abra o link de novo.",
    /** O aviso de um erro fora da API (um defeito, não uma resposta do servidor). */
    defeito: "Algo deu errado ao falar com o servidor. Recarregue a página.",
    /** A sala atual acabou com a troca aberta: o convite continua de pé. */
    trocaSemSala: "O terraço anterior terminou. Você pode entrar no convite.",
    semConexao: "Sem conexão com o servidor.",
    novaTentativa: (segundos: number): string => `Nova tentativa em ${String(segundos)} s.`,
    conexaoDeVolta: "Conexão de volta.",
    sessaoTerminou: "Sua sessão terminou.",
    entreDeNovo: "Entre de novo para continuar.",
    encontroTerminou: "O encontro terminou.",
    semEncontro: "Você ainda não está em um encontro.",
    comoComecar: "Encontre alguém ou abra um convite para começar.",
    falhaAoCarregar: "Não foi possível carregar o encontro.",
    confiraAConexao: "Confira a conexão e tente de novo.",
    deVoltaAoTerraco: (parceiro: string | null): string =>
      parceiro === null ? "De volta ao terraço." : `De volta ao terraço com ${parceiro}.`,
    deVoltaAPraia: (parceiro: string | null): string =>
      parceiro === null ? "De volta à praia." : `De volta à praia com ${parceiro}.`,
    entrouNoTerraco: (parceiro: string | null): string => `Você entrou no terraço de ${parceiro ?? "seu par"}.`,
    entrouNaPraia: (parceiro: string | null): string => `Você entrou no encontro na praia de ${parceiro ?? "seu par"}.`,
    lugarBloqueado: (bloqueio: string): string => `Este lugar está ${bloqueio}. Escolha outro.`,
    pecaDeVolta: (_peca: string, nome: string): string => `${nome} voltou para as suas peças.`,
    confirmacaoDesfeita: "Confirmação desfeita. Ajuste à vontade.",
    confirmacoesZeradas: "De volta à montagem. As confirmações foram zeradas.",
    pedidoEnviado: (espera: string): string => `Pedido enviado. ${espera}`,
    pedidoCancelado: "Pedido cancelado.",
    noiteMantida: "Tudo bem, a noite fica como está.",
    encerramentoPedido: "Pedido para encerrar agora enviado.",
    encontroContinua: "Tudo bem, o encontro continua.",
  },
  en: {
    conviteProprio: "This is the invite to your own terrace. Send it to the other person.",
    jaNesteTerraco: "You're already on this terrace.",
    conviteSemConferir:
      "We couldn't check this invite in this browser. If it's for another terrace, leave this one and open the link again.",
    defeito: "Something went wrong while talking to the server. Reload the page.",
    trocaSemSala: "Your previous terrace ended. You can join with the invite.",
    semConexao: "Can't reach the server.",
    novaTentativa: (segundos) => `Trying again in ${String(segundos)} s.`,
    conexaoDeVolta: "You're back online.",
    sessaoTerminou: "Your session ended.",
    entreDeNovo: "Sign in again to continue.",
    encontroTerminou: "The hangout ended.",
    semEncontro: "You're not in a hangout yet.",
    comoComecar: "Meet someone or open an invite to get started.",
    falhaAoCarregar: "We couldn't load the hangout.",
    confiraAConexao: "Check your connection and try again.",
    deVoltaAoTerraco: (parceiro) =>
      parceiro === null ? "Back on the terrace." : `Back on the terrace with ${parceiro}.`,
    deVoltaAPraia: (parceiro) => (parceiro === null ? "Back on the beach." : `Back on the beach with ${parceiro}.`),
    entrouNoTerraco: (parceiro) => `You joined ${parceiro ?? "the other person"}'s terrace.`,
    entrouNaPraia: (parceiro) => `You joined ${parceiro ?? "the other person"}'s beach hangout.`,
    lugarBloqueado: (bloqueio) => `This spot is ${bloqueio}. Choose another one.`,
    pecaDeVolta: (peca) => `You moved ${peca} back to your items.`,
    confirmacaoDesfeita: "Confirmation undone. Take your time adjusting.",
    confirmacoesZeradas: "Back to setting up. Both confirmations were cleared.",
    pedidoEnviado: (espera) => `Request sent. ${espera}`,
    pedidoCancelado: "Request canceled.",
    noiteMantida: "Okay, the night stays as it is.",
    encerramentoPedido: "You asked to end now.",
    encontroContinua: "Okay, the hangout continues.",
  },
});
