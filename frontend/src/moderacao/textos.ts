// Textos da denúncia, do bloqueio e das ações de segurança. As recusas do servidor vêm da API.

import type { MotivoDenuncia } from "../api/moderacao";
import { emIdioma } from "../idioma/idioma";

export const ACOES_DE_SEGURANCA = emIdioma({
  pt: { rotulo: "Ações de segurança", sair: "Sair", denunciar: "Denunciar", bloquear: "Bloquear" },
  en: { rotulo: "Safety actions", sair: "Leave", denunciar: "Report", bloquear: "Block" },
});

export const BLOQUEIO = emIdioma({
  pt: {
    titulo: (apelido: string) => `Bloquear ${apelido}`,
    texto: (apelido: string) => `Bloquear ${apelido}? Vocês não vão se encontrar de novo.`,
    cancelar: "Cancelar",
    confirmar: "Confirmar bloqueio",
    bloqueando: "Bloqueando…",
    falha: "Não foi possível bloquear agora. Tente de novo.",
  },
  en: {
    titulo: (apelido: string) => `Block ${apelido}`,
    texto: (apelido: string) => `Block ${apelido}? You won't run into each other again.`,
    cancelar: "Cancel",
    confirmar: "Confirm block",
    bloqueando: "Blocking…",
    falha: "We couldn't block this person right now. Try again.",
  },
});

export const DENUNCIA = emIdioma({
  pt: {
    titulo: "Denunciar comportamento",
    explicacaoNaConexao: "A denúncia será registrada para análise. A outra pessoa não recebe o motivo nem os detalhes.",
    explicacaoNoEncontro: "A denúncia encerra o encontro na hora sem avisar a outra pessoa por que terminou.",
    motivo: "Motivo",
    detalhes: (limite: number) => `Detalhes opcionais (até ${String(limite)} caracteres)`,
    detalheLongo: (limite: number) => `O detalhe pode ter até ${String(limite)} caracteres.`,
    enviarAudio: "Enviar os últimos 60 segundos do áudio que recebi",
    dicaDoAudio: "O áudio sai do seu aparelho só se você marcar esta opção, e vai só para a moderação.",
    prazoDoAudio: "O prazo para enviar o áudio expirou. Sua denúncia já foi registrada.",
    audioNaoEnviado: "Sua denúncia foi registrada, mas o áudio não foi enviado.",
    falha: "Não foi possível enviar a denúncia agora. Tente de novo.",
    cancelar: "Cancelar",
    concluir: "Concluir",
    enviar: "Enviar denúncia",
    enviando: "Enviando…",
  },
  en: {
    titulo: "Report behavior",
    explicacaoNaConexao: "We'll review your report. The other person won't see the reason or the details.",
    explicacaoNoEncontro: "Reporting ends the hangout right away. The other person won't be told why it ended.",
    motivo: "Reason",
    detalhes: (limite: number) => `Optional details (up to ${String(limite)} characters)`,
    detalheLongo: (limite: number) => `Details can be up to ${String(limite)} characters long.`,
    enviarAudio: "Send the last 60 seconds of audio I received",
    dicaDoAudio: "Audio leaves your device only if you check this option, and it goes only to our moderators.",
    prazoDoAudio: "The time to send audio has run out. Your report is already saved.",
    audioNaoEnviado: "Your report was saved, but the audio wasn't sent.",
    falha: "We couldn't send your report right now. Try again.",
    cancelar: "Cancel",
    concluir: "Done",
    enviar: "Send report",
    enviando: "Sending…",
  },
});

export const ROTULO_DOS_MOTIVOS = emIdioma({
  pt: {
    PARECE_MENOR: "Parece menor de idade",
    IMAGEM_SENSIVEL: "Imagem sensível",
    ASSEDIO: "Assédio ou ofensa",
    SPAM_OU_GOLPE: "Spam ou golpe",
    OUTRO: "Outro",
  } satisfies Record<MotivoDenuncia, string>,
  en: {
    PARECE_MENOR: "Seems to be under 18",
    IMAGEM_SENSIVEL: "Sensitive image",
    ASSEDIO: "Harassment or insults",
    SPAM_OU_GOLPE: "Spam or scam",
    OUTRO: "Other",
  },
});
