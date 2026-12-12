// Textos dos componentes do terraço e do encontro. Estão no JS inicial de "/": o que só a casca de
// conta usa fica em textosDaCasca.ts.

import { porArtigo } from "../dominio/artigos";
import { emIdioma } from "../idioma/idioma";

export const ENVIANDO = emIdioma({ pt: "Enviando…", en: "Sending…" });

export const ACOES = emIdioma({
  pt: { voltarAAjustar: "Voltar a ajustar", som: "Som", ligado: "ligado", desligado: "desligado" },
  en: { voltarAAjustar: "Keep adjusting", som: "Sound", ligado: "on", desligado: "off" },
});

export const CONVITE = emIdioma({
  pt: {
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
  en: {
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
});

export const ENCERRADO = emIdioma({
  pt: { criarOutro: "Criar outro terraço" },
  en: { criarOutro: "Create another terrace" },
});

export const ENTRADA = emIdioma({
  pt: {
    entrar: "Entrar no terraço",
    criar: "Criar terraço",
    rotuloDoApelido: "Seu apelido",
    dicaDoApelido: "De 1 a 20 caracteres. A outra pessoa vê este nome.",
    avisoDaTroca: "Entrar neste convite encerra o terraço atual para as duas pessoas.",
    continuar: "Continuar no terraço",
  },
  en: {
    entrar: "Join the terrace",
    criar: "Create a terrace",
    rotuloDoApelido: "Your nickname",
    dicaDoApelido: "1 to 20 characters. The other person sees this name.",
    avisoDaTroca: "Joining with this invite ends your current terrace for both of you.",
    continuar: "Stay on the terrace",
  },
});

export const ERRO_DE_CENARIO = emIdioma({
  pt: "Não foi possível carregar o cenário. Recarregue a página.",
  en: "We couldn't load the scene. Reload the page.",
});

export const FALTA = emIdioma({
  pt: {
    titulo: "O que falta",
    pecaCentral: "Peça central",
    daPessoa: (linha: string, nome: string | null): string => `${linha} (${nome ?? "a outra pessoa"})`,
    suaSegunda: "Sua segunda peça",
    segundaDe: (nome: string | null): string => `Segunda peça de ${nome ?? "a outra pessoa"}`,
    feito: ", pronto",
    pendente: ", falta",
  },
  en: {
    titulo: "What's left",
    pecaCentral: "Center item",
    daPessoa: (linha, nome) => `${linha} (${nome ?? "the other person"})`,
    suaSegunda: "Your second item",
    segundaDe: (nome) => `${nome ?? "The other person"}'s second item`,
    feito: ", done",
    pendente: ", not yet",
  },
});

export const SEM_FOTO = emIdioma({ pt: "Sem foto", en: "No photo" });

/** `peca` e `outra` vêm do cenário, já com o artigo: "a manta", "the blanket". */
export const INVENTARIO = emIdioma({
  pt: {
    titulo: "Suas peças",
    escolhaParaAsLaterais: "Escolha uma destas para as laterais:",
    troca: (outra: string, peca: string): string => `Troca ${outra} ${porArtigo(peca)}`,
    mover: (peca: string, lugar: string): string => `Mover ${peca}: ${lugar}`,
  },
  en: {
    titulo: "Your items",
    escolhaParaAsLaterais: "Choose one of these for the sides:",
    troca: (outra, peca) => `Swaps ${outra} for ${peca}`,
    mover: (peca, lugar) => `Move ${peca}: ${lugar}`,
  },
});

export const LINK_DA_CONTA = emIdioma({
  pt: { entrar: "Entrar", minhaConta: "Minha conta" },
  en: { entrar: "Sign in", minhaConta: "My account" },
});

export const PAINEL = emIdioma({
  pt: {
    daPraia: "Painel da praia",
    doTerraco: "Painel do terraço",
    procurando: "Procurando seu terraço…",
    comConvite: "Você recebeu um convite para montar um terraço a dois. Escolha seu apelido.",
    semConvite: "Monte um terraço a dois antes de a noite cair. Comece pelo seu apelido.",
    mandeOConvite:
      "Mande o convite para a outra pessoa. O terraço abre sozinho quando ela entrar; deixe esta janela aberta.",
    pedirParaEncerrar: "Pedir para encerrar",
  },
  en: {
    daPraia: "Beach panel",
    doTerraco: "Terrace panel",
    procurando: "Finding your terrace…",
    comConvite: "You're invited to set up a terrace for two. Choose your nickname.",
    semConvite: "Set up a terrace for two before night falls. Start with your nickname.",
    mandeOConvite:
      "Send the invite to the other person. The terrace opens on its own when they join, so keep this window open.",
    pedirParaEncerrar: "Ask to end",
  },
});

export const PAR = emIdioma({
  pt: { voce: "(você)", semSinal: " · sem sinal" },
  en: { voce: "(you)", semSinal: " · no signal" },
});

export const RESULTADO = emIdioma({
  pt: {
    pedirAjuste: "Pedir para ajustar",
    cancelarPedido: "Cancelar pedido",
    aceitarAjuste: "Aceitar o ajuste",
    agoraNao: "Agora não",
    verPainel: "Ver o painel",
    verCeu: "Ver o céu",
  },
  en: {
    pedirAjuste: "Ask to adjust",
    cancelarPedido: "Cancel request",
    aceitarAjuste: "Agree to adjust",
    agoraNao: "Not now",
    verPainel: "Show the panel",
    verCeu: "See the sky",
  },
});

export const RODAPE = emIdioma({
  pt: {
    termos: "Termos de uso",
    privacidade: "Privacidade",
    seguranca: "Segurança",
    denunciar: "Denunciar",
    encarregado: "Encarregado de dados",
    contato: "Contato",
  },
  en: {
    termos: "Terms of Use",
    privacidade: "Privacy",
    seguranca: "Safety",
    denunciar: "Report",
    encarregado: "Data protection contact",
    contato: "Contact",
  },
});

export const TOPO = emIdioma({
  pt: { titulo: "Antes da primeira estrela", sair: "Sair", continuar: "Continuar no terraço" },
  en: { titulo: "Before the first star", sair: "Leave", continuar: "Stay on the terrace" },
});
