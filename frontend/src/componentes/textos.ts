// Textos dos componentes do terraço e do encontro. Estão no JS inicial de "/": o que só a casca de
// conta usa fica em textosDaCasca.ts.

import { porArtigo } from "../dominio/artigos";

export const componentes = {
  COMUNS: { enviando: "Enviando…", semFoto: "Sem foto" },

  ACOES: { voltarAAjustar: "Voltar a ajustar", som: "Som", ligado: "ligado", desligado: "desligado" },

  CONVITE: {
    titulo: "Convite",
    rotuloDoLink: "Link para a outra pessoa",
    copiar: "Copiar convite",
    copiado: "Convite copiado.",
    copiadoParaTestar: "Convite copiado. Abra-o em outra janela anônima ou em outro navegador.",
    selecionadoNoToque: "O link está selecionado. Toque e segure nele para copiar.",
    selecionado: "O link está selecionado. Copie com Ctrl+C (ou ⌘+C).",
    dicaPrivado: "O convite vale para uma entrada. Quem recebe precisa ter conta no Duora.",
    dicaNoToque: "O convite vale para uma entrada.",
    dicaParaTestar:
      "Para testar por conta própria, abra o link em uma janela anônima ou em outro navegador: cada janela é uma pessoa. O convite vale para uma entrada.",
  },

  ENCERRADO: { criarOutro: "Criar outro terraço" },

  ENTRADA: {
    entrar: "Entrar no terraço",
    criar: "Criar terraço",
    rotuloDoApelido: "Seu apelido",
    dicaDoApelido: "De 1 a 20 caracteres. A outra pessoa vê este nome.",
    avisoDaTroca: "Entrar neste convite encerra o terraço atual para as duas pessoas.",
    continuar: "Continuar no terraço",
  },

  ERRO_DE_CENARIO: { naoCarregou: "Não foi possível carregar o cenário. Recarregue a página." },

  FALTA: {
    titulo: "O que falta",
    pecaCentral: "Peça central",
    daPessoa: (linha: string, nome: string | null): string => `${linha} (${nome ?? "a outra pessoa"})`,
    suaSegunda: "Sua segunda peça",
    segundaDe: (nome: string | null): string => `Segunda peça de ${nome ?? "a outra pessoa"}`,
    feito: ", pronto",
    pendente: ", falta",
  },

  /** `peca` e `outra` vêm do cenário, já com o artigo: "a manta", "the blanket". */
  INVENTARIO: {
    titulo: "Suas peças",
    escolhaParaAsLaterais: "Escolha uma destas para as laterais:",
    troca: (outra: string, peca: string): string => `Troca ${outra} ${porArtigo(peca)}`,
    mover: (peca: string, lugar: string): string => `Mover ${peca}: ${lugar}`,
  },

  LINK_DA_CONTA: { entrar: "Entrar", minhaConta: "Minha conta" },

  PAINEL: {
    daPraia: "Painel da praia",
    doTerraco: "Painel do terraço",
    procurando: "Procurando seu terraço…",
    comConvite: "Você recebeu um convite para montar um terraço a dois. Escolha seu apelido.",
    semConvite: "Monte um terraço a dois antes de a noite cair. Comece pelo seu apelido.",
    mandeOConvite:
      "Mande o convite para a outra pessoa. O terraço abre sozinho quando ela entrar; deixe esta janela aberta.",
    pedirParaEncerrar: "Pedir para encerrar",
  },

  PAR: { voce: "(você)", semSinal: " · sem sinal" },

  RESULTADO: {
    pedirAjuste: "Pedir para ajustar",
    cancelarPedido: "Cancelar pedido",
    aceitarAjuste: "Aceitar o ajuste",
    agoraNao: "Agora não",
    verPainel: "Ver o painel",
    verCeu: "Ver o céu",
  },

  RODAPE: {
    termos: "Termos de uso",
    privacidade: "Privacidade",
    seguranca: "Segurança",
    denunciar: "Denunciar",
    encarregado: "Encarregado de dados",
    contato: "Contato",
  },

  TOPO: { titulo: "Antes da primeira estrela", sair: "Sair", continuar: "Continuar no terraço" },
};

export type TextosDosComponentes = typeof componentes;

export const {
  COMUNS,
  ACOES,
  CONVITE,
  ENCERRADO,
  ENTRADA,
  ERRO_DE_CENARIO,
  FALTA,
  INVENTARIO,
  LINK_DA_CONTA,
  PAINEL,
  PAR,
  RESULTADO,
  RODAPE,
  TOPO,
} = componentes;
