import type { ReactElement } from "react";
import { type FimDaChamada, type SituacaoDaVoz, TEXTO_FALHA_CONEXAO, TEXTO_VOZ_FORA_DO_AR } from "./useChamadaDeVoz";

const ESPERANDO = "bg-ambar motion-safe:animate-pulse";

const APARENCIA: Record<SituacaoDaVoz | FimDaChamada, { texto: string; ponto: string; cor?: string }> = {
  conectando: { texto: "Conectando a voz…", ponto: ESPERANDO },
  conectada: { texto: "Voz conectada.", ponto: "bg-verde-agua" },
  reconectando: { texto: "A voz caiu. Reconectando…", ponto: ESPERANDO },
  indisponivel: { texto: TEXTO_VOZ_FORA_DO_AR, ponto: "bg-coral", cor: "text-coral" },
  falhou: { texto: TEXTO_FALHA_CONEXAO, ponto: "bg-coral", cor: "text-coral" },
  encerrada: { texto: "Chamada encerrada.", ponto: "bg-texto-3" },
  "nao-atendida": { texto: "A chamada não foi atendida.", ponto: "bg-texto-3" },
};

export interface PropsEstadoDaVoz {
  situacao: SituacaoDaVoz | null;
  fim: FimDaChamada | null;
  /** Toma o lugar do texto padrão, para a mudança ser anunciada por uma região só. */
  mensagem?: string | null;
}

export function EstadoDaVoz({ situacao, fim, mensagem = null }: PropsEstadoDaVoz): ReactElement | null {
  const estado = situacao ?? fim;
  if (estado === null) return null;
  const { texto, ponto, cor = "text-texto-2" } = APARENCIA[estado];
  return (
    <p role="status" className="m-0 flex max-w-[40ch] items-start gap-(--e-2) text-[0.875rem] leading-[1.45]">
      <span
        aria-hidden="true"
        className={`mt-[0.45em] size-2 flex-none rounded-full forced-colors:bg-[CanvasText] ${ponto}`}
      />
      <span className={cor}>{mensagem ?? texto}</span>
    </p>
  );
}
