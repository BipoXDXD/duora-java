import { type ReactElement, type SyntheticEvent, useEffect, useId, useRef, useState } from "react";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM, seDisponivel } from "../componentes/estilos";

export interface PropsAvisoDeImagens {
  aberto: boolean;
  enviando?: boolean;
  aoPermitir: () => void;
  aoFechar: () => void;
}

/** Aviso obrigatório antes de habilitar envio de imagens no encontro. */
export function AvisoDeImagens({ aberto, enviando = false, aoPermitir, aoFechar }: PropsAvisoDeImagens): ReactElement {
  const [entendi, definirEntendi] = useState(false);
  const dialogo = useRef<HTMLDialogElement>(null);
  const cancelarRef = useRef<HTMLButtonElement>(null);
  const origem = useRef<HTMLElement | null>(null);
  const abertoAtual = useRef(aberto);
  const idDoTitulo = useId();
  const idDoTexto = useId();
  const idDaCaixa = useId();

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

  function fechar() {
    definirEntendi(false);
    aoFechar();
  }

  function aoPedirParaFechar(evento: SyntheticEvent<HTMLDialogElement>) {
    evento.preventDefault();
    fechar();
  }

  function aoFecharDialogo() {
    if (abertoAtual.current) {
      definirEntendi(false);
      aoFechar();
    }
    const ativo = document.activeElement;
    const focoSolto = ativo === null || ativo === document.body || dialogo.current?.contains(ativo) === true;
    if (focoSolto && origem.current?.isConnected) {
      origem.current.focus();
    }
    origem.current = null;
  }

  const indisponivel = !entendi || enviando;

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
        Permitir envio de imagens
      </h2>
      {aberto && (
        <>
          <p id={idDoTexto} className="mt-(--e-3) mb-0 text-texto-2 leading-[1.5]">
            As imagens só ligam quando os dois aceitam, chegam borradas para proteger você, podem ser desligadas a
            qualquer hora e qualquer imagem pode ser denunciada.
          </p>
          <label htmlFor={idDaCaixa} className="mt-(--e-4) flex items-start gap-(--e-3) cursor-pointer">
            <input
              id={idDaCaixa}
              type="checkbox"
              checked={entendi}
              onChange={(evento) => {
                definirEntendi(evento.target.checked);
              }}
              className="mt-1 h-[20px] w-[20px] accent-ambar cursor-pointer"
            />
            <span>Entendi as regras</span>
          </label>
          <div className="mt-(--e-6) flex flex-wrap justify-end gap-(--e-3)">
            <button ref={cancelarRef} type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={fechar}>
              Cancelar
            </button>
            <button
              type="button"
              className={BOTAO_PRIMARIO}
              aria-disabled={indisponivel ? true : undefined}
              onClick={seDisponivel(indisponivel, aoPermitir)}
            >
              {enviando ? "Permitindo…" : "Permitir"}
            </button>
          </div>
        </>
      )}
    </dialog>
  );
}
