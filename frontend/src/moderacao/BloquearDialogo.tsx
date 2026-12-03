import { type ReactElement, type RefObject, type SyntheticEvent, useEffect, useId, useRef, useState } from "react";
import { bloquear, type ContextoDenuncia } from "../api/moderacao";
import { ErroHttp } from "../api/http";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, ERRO_DE_CAMPO, seDisponivel } from "../componentes/estilos";

export interface PropsBloquearDialogo {
  aberto: boolean;
  apelido: string;
  contexto: ContextoDenuncia;
  aoConcluir?: () => void;
  aoFechar: () => void;
}

function ConteudoBloqueio({
  idDoTexto,
  cancelarRef,
  apelido,
  contexto,
  aoConcluir,
  aoCancelar,
}: {
  idDoTexto: string;
  cancelarRef: RefObject<HTMLButtonElement | null>;
  apelido: string;
  contexto: ContextoDenuncia;
  aoConcluir?: () => void;
  aoCancelar: () => void;
}): ReactElement {
  const [enviando, definirEnviando] = useState(false);
  const [erro, definirErro] = useState("");

  async function confirmar() {
    if (enviando) {
      return;
    }
    definirEnviando(true);
    definirErro("");
    try {
      await bloquear(contexto);
      aoCancelar();
      aoConcluir?.();
    } catch (e) {
      if (e instanceof ErroHttp && e.mensagem) {
        definirErro(e.mensagem);
      } else {
        definirErro("Não foi possível bloquear agora. Tente de novo.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <>
      <p id={idDoTexto} className="mt-(--e-3) mb-0 text-texto-2 leading-[1.5]">
        Bloquear {apelido}? Vocês não vão se encontrar de novo.
      </p>
      <p role="alert" aria-live="polite" className={`${ERRO_DE_CAMPO} mt-(--e-2)`}>
        {erro}
      </p>
      <div className="mt-(--e-6) flex flex-wrap justify-end gap-(--e-3)">
        <button ref={cancelarRef} type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={aoCancelar}>
          Cancelar
        </button>
        <button
          type="button"
          className={BOTAO_PERIGO}
          aria-disabled={enviando ? true : undefined}
          onClick={seDisponivel(enviando, () => {
            void confirmar();
          })}
        >
          {enviando ? "Bloqueando…" : "Confirmar bloqueio"}
        </button>
      </div>
    </>
  );
}

/** Confirmação antes de bloquear a outra pessoa e encerrar o encontro. */
export function BloquearDialogo({
  aberto,
  apelido,
  contexto,
  aoConcluir,
  aoFechar,
}: PropsBloquearDialogo): ReactElement {
  const dialogo = useRef<HTMLDialogElement>(null);
  const cancelarRef = useRef<HTMLButtonElement>(null);
  const origem = useRef<HTMLElement | null>(null);
  const abertoAtual = useRef(aberto);
  const idDoTitulo = useId();
  const idDoTexto = useId();

  useEffect(() => {
    abertoAtual.current = aberto;
    const elemento = dialogo.current;
    if (elemento === null) {
      return;
    }
    if (aberto && !elemento.open) {
      origem.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
      elemento.showModal();
      cancelarRef.current?.focus();
    } else if (!aberto && elemento.open) {
      elemento.close();
    }
  }, [aberto]);

  function aoPedirParaFechar(evento: SyntheticEvent<HTMLDialogElement>) {
    evento.preventDefault();
    aoFechar();
  }

  function aoFecharDialogo() {
    if (abertoAtual.current) {
      aoFechar();
    }
    const ativo = document.activeElement;
    const focoSolto = ativo === null || ativo === document.body || dialogo.current?.contains(ativo) === true;
    if (focoSolto && origem.current?.isConnected) {
      origem.current.focus();
    }
    origem.current = null;
  }

  return (
    <dialog
      ref={dialogo}
      aria-modal="true"
      aria-labelledby={idDoTitulo}
      aria-describedby={idDoTexto}
      onCancel={aoPedirParaFechar}
      onClose={aoFecharDialogo}
      className={[
        "m-auto w-[28rem] max-w-[calc(100vw-2*var(--e-4))] p-(--e-6) celular:p-(--e-5)",
        "rounded-(--raio) border border-ceu-600 bg-noite-800 text-marfim backdrop:bg-noite-950/80",
      ].join(" ")}
    >
      <h2 id={idDoTitulo} className="m-0 font-titulo font-semibold text-[1.5rem] leading-[1.2]">
        Bloquear {apelido}
      </h2>
      {aberto && (
        <ConteudoBloqueio
          idDoTexto={idDoTexto}
          cancelarRef={cancelarRef}
          apelido={apelido}
          contexto={contexto}
          aoConcluir={aoConcluir}
          aoCancelar={aoFechar}
        />
      )}
    </dialog>
  );
}
