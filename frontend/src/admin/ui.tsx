import type { ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, seDisponivel } from "../componentes/estilos";
import type { Severidade } from "./api";
import { classesSeveridade, descricaoSeveridade } from "./formatacao";

export function SeloDeSeveridade({ severidade }: { severidade: Severidade }): ReactElement {
  return (
    <span
      className={`inline-flex items-center gap-(--e-1) px-2 py-0.5 rounded-md text-[0.75rem] leading-[1.3] tracking-wide ${classesSeveridade(severidade)}`}
      aria-label={`Severidade ${severidade} (${descricaoSeveridade(severidade)})`}
    >
      {severidade}
    </span>
  );
}

export function SeloVencida(): ReactElement {
  return (
    <span className="inline-flex items-center px-2 py-0.5 rounded-md border border-coral bg-noite-950 text-coral text-[0.75rem] font-semibold leading-[1.3]">
      Vencida
    </span>
  );
}

export function EstadoDeCarregamento({ texto }: { texto: string }): ReactElement {
  return (
    <p role="status" className="m-0 py-(--e-5) text-texto-2 text-[1rem]">
      {texto}
    </p>
  );
}

export function EstadoDeErro({
  mensagem,
  aoTentarDeNovo,
}: {
  mensagem: string;
  aoTentarDeNovo?: () => void;
}): ReactElement {
  return (
    <div className="p-(--e-4) rounded-(--raio) border border-coral bg-noite-950 grid gap-(--e-3) justify-items-start">
      <p role="alert" className="m-0 text-coral font-semibold">
        {mensagem}
      </p>
      {aoTentarDeNovo !== undefined && (
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={aoTentarDeNovo}>
          Tentar de novo
        </button>
      )}
    </div>
  );
}

export function EstadoVazio({ texto }: { texto: string }): ReactElement {
  return (
    <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800">
      <p className="m-0 text-texto-2">{texto}</p>
    </div>
  );
}

export function PaginacaoDaFila({
  pagina,
  temProxima,
  carregando,
  aoMudarPagina,
}: {
  pagina: number;
  temProxima: boolean;
  carregando: boolean;
  aoMudarPagina: (novaPagina: number) => void;
}): ReactElement {
  return (
    <nav aria-label="Paginação da fila" className="flex flex-wrap items-center justify-between gap-(--e-3) pt-(--e-2)">
      <button
        type="button"
        className={BOTAO_SECUNDARIO_SEM_MARGEM}
        aria-disabled={pagina === 0 || carregando ? true : undefined}
        onClick={seDisponivel(pagina === 0 || carregando, () => {
          aoMudarPagina(pagina - 1);
        })}
      >
        Mais recentes
      </button>
      <span className="text-[0.875rem] text-texto-3 tabular-nums">Página {String(pagina + 1)}</span>
      <button
        type="button"
        className={BOTAO_SECUNDARIO_SEM_MARGEM}
        aria-disabled={!temProxima || carregando ? true : undefined}
        onClick={seDisponivel(!temProxima || carregando, () => {
          aoMudarPagina(pagina + 1);
        })}
      >
        Mais antigas
      </button>
    </nav>
  );
}
