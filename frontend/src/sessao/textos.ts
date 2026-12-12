// Avisos e instruções da sessão do terraço. `peca` e `lugar` vêm do cenário: a peça já com o artigo
// ("a manta", "the blanket"), e `local` é o "No terraço" dele em minúscula.

export const sessao = {
  /** O que mudou na sala e a instrução da vez. */
  NOVIDADE: {
    tochasAcesas: "As tochas acenderam.",
    lanternasAcesas: "As lanternas acenderam.",
    entrou: (parceiro: string, local: string): string => `${parceiro} entrou ${local}.`,
    escolhamAsPrimeiras: "Escolham as primeiras peças.",
    aceitou: (parceiro: string): string => `${parceiro} aceitou. De volta à montagem.`,
    confirmacaoDesfeita: "A composição mudou e sua confirmação foi desfeita. Confirme de novo quando quiser.",
    confirmou: (parceiro: string): string => `${parceiro} confirmou esta composição.`,
    manteveANoite: (parceiro: string): string => `${parceiro} prefere manter esta noite.`,
    cancelouOPedido: (parceiro: string): string => `${parceiro} cancelou o pedido.`,
    /** O mesmo texto para quem confirmou por último e para quem soube pelo polling. */
    noiteRevelada: "Vocês confirmaram. Olhem o céu.",
    sugeriu: (parceiro: string, peca: string, lugar: string): string => `${parceiro} sugeriu mover ${peca}: ${lugar}.`,
    voceSugeriu: (parceiro: string, peca: string, lugar: string): string =>
      `Você sugeriu que ${parceiro} mova ${peca}: ${lugar}.`,
  },

  INSTRUCAO: {
    /** O fim da instrução com teclado à mão: o Esc desfaz a escolha. */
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

  SESSAO: {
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
};

export type TextosDaSessao = typeof sessao;

export const { NOVIDADE, INSTRUCAO, SESSAO } = sessao;
