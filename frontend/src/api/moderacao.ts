// Cliente de denúncia e bloqueio internos com resolução do outro no servidor.
// Esquemas estritos com valibot: campos inesperados viram ErroHttp RESPOSTA_INVALIDA.

import * as v from "valibot";
import { requisitarHttp } from "./http";
import { lerResposta } from "./lerResposta";

export type MotivoDenuncia = "PARECE_MENOR" | "IMAGEM_SENSIVEL" | "ASSEDIO" | "SPAM_OU_GOLPE" | "OUTRO";

export type TipoContextoDenuncia =
  "ENCONTRO" | "MENSAGEM_ENCONTRO" | "IMAGEM_ENCONTRO" | "CONEXAO" | "MENSAGEM_CONEXAO";

export interface ContextoDenuncia {
  tipo: TipoContextoDenuncia;
  id: string;
}

const EsquemaDenunciaRegistrada = v.strictObject({
  registrada: v.literal(true),
  id: v.string(),
});

export type DenunciaRegistrada = v.InferOutput<typeof EsquemaDenunciaRegistrada>;

export async function denunciar(pedido: {
  motivo: MotivoDenuncia;
  detalhe?: string;
  contexto: ContextoDenuncia;
  sinal?: AbortSignal;
}): Promise<DenunciaRegistrada> {
  const detalheLimpo = pedido.detalhe?.trim();
  const corpo =
    detalheLimpo && detalheLimpo.length > 0
      ? { motivo: pedido.motivo, detalhe: detalheLimpo, contexto: pedido.contexto }
      : { motivo: pedido.motivo, contexto: pedido.contexto };
  const resposta = await requisitarHttp("POST", "/denuncias", { corpo, sinal: pedido.sinal });
  return lerResposta(EsquemaDenunciaRegistrada, resposta.status, resposta.dados);
}

export async function enviarClipe(
  denunciaId: string,
  audio: Blob,
  consentimento: true,
  sinal?: AbortSignal,
): Promise<void> {
  const formulario = new FormData();
  formulario.append("audio", audio, "clipe.wav");
  formulario.append("consentimento", String(consentimento));
  await requisitarHttp("POST", `/denuncias/${encodeURIComponent(denunciaId)}/clipe`, {
    formulario,
    sinal,
  });
}

export async function bloquear(contexto: ContextoDenuncia): Promise<void> {
  await requisitarHttp("POST", "/bloqueios", { corpo: { contexto } });
}
