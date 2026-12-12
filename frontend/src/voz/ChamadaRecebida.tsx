import { type ReactElement, useCallback, useEffect, useRef, useState } from "react";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../componentes/estilos";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";
import { analisarReferenciaDaChamada, executarAcaoDaChamada, obterChamadaAtual, obterChamadaPorId } from "./api";
import type { VisaoDaChamada } from "./tipos";
import { CHAMADA_RECEBIDA } from "./textos";

export interface PropsChamadaRecebida {
  ativa: boolean;
  caminhoAtual?: string;
  aoAbrirConversa?: (caminho: string) => void;
  canalEventos?: Canal;
}

function chamadaRecebidaExibivel(visao: VisaoDaChamada | null, caminhoAtual: string): visao is VisaoDaChamada {
  if (visao === null) return false;
  if (visao.contexto.tipo !== "CONEXAO" || visao.estado !== "TOCANDO" || !visao.educado) {
    return false;
  }
  const caminhoConversa = `/conexoes/${visao.contexto.id}`;
  return caminhoAtual !== caminhoConversa;
}

function ObservadorDeEventosDaChamada({
  canalEventos,
  aoMudarChamada,
  aoReconectar,
}: {
  canalEventos: Canal;
  aoMudarChamada: (chamadaId: string) => void;
  aoReconectar: () => void;
}): null {
  useEvento<unknown>(
    "voz.chamada",
    (dados) => {
      const ref = analisarReferenciaDaChamada(dados);
      if (ref !== null) {
        aoMudarChamada(ref.chamadaId);
      }
    },
    canalEventos,
  );
  useAoReconectar(aoReconectar, canalEventos);
  return null;
}

export function ChamadaRecebida({
  ativa,
  caminhoAtual = "",
  aoAbrirConversa = (url: string) => {
    location.assign(url);
  },
  canalEventos = canal,
}: PropsChamadaRecebida): ReactElement | null {
  const chaveAtual = `${String(ativa)}:${caminhoAtual}`;
  const [estado, definirEstado] = useState<{ chave: string; visao: VisaoDaChamada | null }>({
    chave: chaveAtual,
    visao: null,
  });
  const [ocupado, definirOcupado] = useState(false);
  const geracaoRef = useRef(0);
  const controladorRef = useRef<AbortController | null>(null);

  const consultar = useCallback(
    (chamadaId: string | null) => {
      if (!ativa) return;
      const genAtivo = geracaoRef.current;
      const controlador = controladorRef.current;
      if (controlador === null) return;
      const promessa =
        chamadaId !== null ? obterChamadaPorId(chamadaId, controlador.signal) : obterChamadaAtual(controlador.signal);
      void promessa
        .then((visao) => {
          if (geracaoRef.current !== genAtivo) return;
          definirEstado({
            chave: chaveAtual,
            visao: chamadaRecebidaExibivel(visao, caminhoAtual) ? visao : null,
          });
        })
        .catch(() => undefined);
    },
    [ativa, caminhoAtual, chaveAtual],
  );

  useEffect(() => {
    const genAtivo = ++geracaoRef.current;
    const controlador = new AbortController();
    controladorRef.current = controlador;

    if (ativa) {
      void obterChamadaAtual(controlador.signal)
        .then((visao) => {
          if (geracaoRef.current !== genAtivo) return;
          definirEstado({
            chave: chaveAtual,
            visao: chamadaRecebidaExibivel(visao, caminhoAtual) ? visao : null,
          });
        })
        .catch(() => undefined);
    }

    return () => {
      geracaoRef.current += 1;
      controlador.abort();
    };
  }, [ativa, caminhoAtual, chaveAtual]);

  const recebida = estado.chave === chaveAtual ? estado.visao : null;
  const podeAssinar = ativa && (canalEventos !== canal || typeof EventSource !== "undefined");

  return (
    <>
      {podeAssinar && (
        <ObservadorDeEventosDaChamada
          canalEventos={canalEventos}
          aoMudarChamada={(chamadaId) => {
            consultar(chamadaId);
          }}
          aoReconectar={() => {
            consultar(null);
          }}
        />
      )}
      {ativa && chamadaRecebidaExibivel(recebida, caminhoAtual) && (
        <aside
          aria-label={CHAMADA_RECEBIDA.nome}
          className="mb-(--e-4) flex flex-wrap items-center justify-between gap-(--e-3) rounded-(--raio) border border-ambar/60 bg-noite-800 px-(--e-4) py-(--e-3)"
        >
          <p role="status" className={`${DICA} text-marfim`}>
            {CHAMADA_RECEBIDA.texto}
          </p>
          <div className="flex flex-wrap items-center gap-(--e-2)">
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              onClick={() => {
                aoAbrirConversa(`/conexoes/${encodeURIComponent(recebida.contexto.id)}`);
              }}
            >
              {CHAMADA_RECEBIDA.abrir}
            </button>
            <button
              type="button"
              className={BOTAO_PERIGO}
              aria-disabled={ocupado || undefined}
              onClick={() => {
                if (ocupado) return;
                definirOcupado(true);
                void executarAcaoDaChamada(recebida.chamadaId, "recusar", recebida.negociacao)
                  .then(() => {
                    definirEstado({ chave: chaveAtual, visao: null });
                  })
                  .catch(() => undefined)
                  .finally(() => {
                    definirOcupado(false);
                  });
              }}
            >
              {CHAMADA_RECEBIDA.recusar}
            </button>
          </div>
        </aside>
      )}
    </>
  );
}
