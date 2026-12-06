import type { Severidade } from "./api";

const ROTULOS_MOTIVO: Record<string, string> = {
  PARECE_MENOR: "Parece menor de idade",
  IMAGEM_SENSIVEL: "Imagem sensível",
  IMAGEM_INTIMA: "Imagem íntima não consentida",
  ABUSO_INFANTIL: "Suspeita de abuso infantil",
  ASSEDIO: "Assédio",
  SPAM_OU_GOLPE: "Spam ou golpe",
  GOLPE: "Golpe",
  FOTO_SENSIVEL: "Foto de perfil proibida",
  OUTRO: "Outro motivo",
};

const ROTULOS_ACAO: Record<string, string> = {
  DENUNCIA_CONFIRMADA: "Denúncia confirmada",
  DENUNCIA_DESCARTADA: "Denúncia descartada",
  FOTO_APROVADA: "Foto aprovada",
  FOTO_RECUSADA: "Foto recusada",
  FOTO_RECUSADA_E_BANIDA: "Foto recusada e conta banida",
  CONTA_BANIDA: "Conta banida",
  CONTA_REATIVADA: "Conta reativada",
  RECURSO_MANTIDO: "Recurso mantido",
  RECURSO_REVERTIDO: "Recurso revertido",
  DENUNCIA_PUBLICA_RESOLVIDA: "Denúncia pública resolvida",
  CASO_ABERTO: "Caso de abuso aberto",
  REPORTE_REGISTRADO: "Reporte registrado",
  MATERIAL_APAGADO: "Material apagado",
  MATERIAL_VISTO: "Material visualizado",
  AVISO_LEGAL_ENVIADO: "Aviso legal enviado",
  CADASTRO_ALTERADO: "Cadastro alterado",
  CAPACIDADE_ALTERADA: "Capacidade alterada",
};

const ROTULOS_SITUACAO: Record<string, string> = {
  PENDENTE: "Pendente",
  AGUARDANDO_VERIFICACAO: "Aguardando verificação",
  ATIVA: "Ativa",
  SUSPENSA: "Suspensa",
  BANIDA: "Banida",
  EXCLUIDA: "Excluída",
};

export function rotuloMotivo(motivo: string): string {
  return ROTULOS_MOTIVO[motivo] ?? motivo;
}

export function rotuloAcao(tipo: string): string {
  return ROTULOS_ACAO[tipo] ?? tipo;
}

export function rotuloSituacao(situacao: string): string {
  return ROTULOS_SITUACAO[situacao] ?? situacao;
}

export function horasDesde(iso: string, agoraMs = Date.now()): number {
  const instante = Date.parse(iso);
  if (Number.isNaN(instante)) {
    return 0;
  }
  return Math.max(0, Math.floor((agoraMs - instante) / 3_600_000));
}

export function formatarIdadeEmHoras(iso: string, agoraMs = Date.now()): string {
  return `há ${String(horasDesde(iso, agoraMs))} h`;
}

export function formatarDataHora(iso: string): string {
  const data = new Date(iso);
  if (Number.isNaN(data.getTime())) {
    return iso;
  }
  return new Intl.DateTimeFormat("pt-BR", {
    dateStyle: "short",
    timeStyle: "short",
  }).format(data);
}

export function formatarDuracaoAudio(duracaoMs: number): string {
  const segundos = Math.max(1, Math.round(duracaoMs / 1000));
  return `Duração do áudio: ${String(segundos)} s`;
}

export function classesSeveridade(severidade: Severidade): string {
  switch (severidade) {
    case "P0":
      return "bg-coral text-noite-950 font-semibold";
    case "P1":
      return "bg-ambar text-ambar-tinta font-semibold";
    case "P2":
      return "border border-ceu-600 bg-noite-700 text-texto-2 font-semibold";
  }
}

export function descricaoSeveridade(severidade: Severidade): string {
  switch (severidade) {
    case "P0":
      return "Crítico";
    case "P1":
      return "Atenção";
    case "P2":
      return "Padrão";
  }
}
