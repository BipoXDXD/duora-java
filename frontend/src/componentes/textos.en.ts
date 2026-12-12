import type { TextosDosComponentes } from "./textos";

export const componentes: TextosDosComponentes = {
  COMUNS: { enviando: "Sending…", semFoto: "No photo" },

  ACOES: { voltarAAjustar: "Go back to adjusting", som: "Sound", ligado: "on", desligado: "off" },

  CONVITE: {
    titulo: "Invite",
    rotuloDoLink: "Link for the other person",
    copiar: "Copy invite",
    copiado: "Invite copied.",
    copiadoParaTestar: "Invite copied. Open it in a private window or another browser.",
    selecionadoNoToque: "The link is selected. Touch and hold it to copy.",
    selecionado: "The link is selected. Copy it with Ctrl+C (or ⌘+C).",
    dicaPrivado: "This invite works once. The other person needs a Duora account.",
    dicaNoToque: "This invite works once.",
    dicaParaTestar:
      "To try it on your own, open the link in a private window or another browser: each window is one person. This invite works once.",
  },

  ENCERRADO: { criarOutro: "Create another terrace" },

  ENTRADA: {
    entrar: "Join the terrace",
    criar: "Create a terrace",
    rotuloDoApelido: "Your nickname",
    dicaDoApelido: "1 to 20 characters. The other person sees this name.",
    avisoDaTroca: "Joining with this invite ends your current terrace for both of you.",
    continuar: "Stay on the terrace",
  },

  ERRO_DE_CENARIO: { naoCarregou: "We couldn't load the scene. Reload the page." },

  FALTA: {
    titulo: "What's left",
    pecaCentral: "Center item",
    daPessoa: (linha, nome) => `${linha} (${nome ?? "the other person"})`,
    suaSegunda: "Your second item",
    segundaDe: (nome) => `${nome ?? "The other person"}'s second item`,
    feito: ", done",
    pendente: ", not yet",
  },

  INVENTARIO: {
    titulo: "Your items",
    escolhaParaAsLaterais: "Choose one of these for the sides:",
    troca: (outra, peca) => `Swaps ${outra} for ${peca}`,
    mover: (peca, lugar) => `Move ${peca} to the ${lugar}`,
  },

  LINK_DA_CONTA: { entrar: "Sign in", minhaConta: "My account" },

  PAINEL: {
    daPraia: "Beach panel",
    doTerraco: "Terrace panel",
    procurando: "Finding your terrace…",
    comConvite: "You're invited to set up a terrace for two. Choose your nickname.",
    semConvite: "Set up a terrace for two before night falls. Start with your nickname.",
    mandeOConvite:
      "Send the invite to the other person. The terrace opens on its own when they join, so keep this window open.",
    pedirParaEncerrar: "Ask to end",
  },

  PAR: { voce: "(you)", semSinal: " · no signal" },

  RESULTADO: {
    pedirAjuste: "Ask to adjust",
    cancelarPedido: "Cancel request",
    aceitarAjuste: "Agree to adjust",
    agoraNao: "Not now",
    verPainel: "Show the panel",
    verCeu: "See the sky",
  },

  RODAPE: {
    termos: "Terms of Use",
    privacidade: "Privacy",
    seguranca: "Safety",
    denunciar: "Report",
    encarregado: "Data protection contact",
    contato: "Contact",
  },

  TOPO: { titulo: "Before the first star", sair: "Leave", continuar: "Stay on the terrace" },
};
