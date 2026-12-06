import { useEffect, useId, useRef, useState, type ReactElement, type SyntheticEvent } from "react";
import {
  BOTAO_PERIGO,
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  ENTRADA_DE_TEXTO,
  ERRO_DE_CAMPO,
  ROTULO,
  seDisponivel,
} from "../componentes/estilos";

export interface PropsDialogoDeDecisao {
  aberto: boolean;
  titulo: string;
  texto: string;
  acao: string;
  perigosa?: boolean;
  ocultarNota?: boolean;
  enviando: boolean;
  erro?: string | null;
  aoConfirmar: (nota?: string) => void;
  aoCancelar: () => void;
}

/**
 * Diálogo modal acessível para decisões administrativas com separação explícita de nota interna
 * privada (que nunca é enviada à pessoa denunciada).
 */
export function DialogoDeDecisao({
  aberto,
  titulo,
  texto,
  acao,
  perigosa = true,
  ocultarNota = false,
  enviando,
  erro = null,
  aoConfirmar,
  aoCancelar,
}: PropsDialogoDeDecisao): ReactElement {
  const dialogo = useRef<HTMLDialogElement>(null);
  const cancelar = useRef<HTMLButtonElement>(null);
  const origem = useRef<HTMLElement | null>(null);
  const abertoAtual = useRef(aberto);
  const [nota, definirNota] = useState("");
  const idTitulo = useId();
  const idTexto = useId();
  const idNota = useId();
  const idErro = useId();

  useEffect(() => {
    abertoAtual.current = aberto;
    const elemento = dialogo.current;
    if (elemento === null) {
      return;
    }
    if (aberto && !elemento.open) {
      origem.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
      elemento.showModal();
      cancelar.current?.focus();
    } else if (!aberto && elemento.open) {
      elemento.close();
    }
  }, [aberto]);

  function fecharESair(): void {
    definirNota("");
    aoCancelar();
  }

  function aoPedirParaFechar(evento: SyntheticEvent<HTMLDialogElement>): void {
    evento.preventDefault();
    if (!enviando) {
      fecharESair();
    }
  }

  function aoFechar(): void {
    if (dialogo.current?.open) {
      return;
    }
    if (abertoAtual.current) {
      definirNota("");
      aoCancelar();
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
      aria-labelledby={idTitulo}
      aria-describedby={idTexto}
      aria-busy={enviando ? true : undefined}
      onCancel={aoPedirParaFechar}
      onClose={aoFechar}
      className={[
        "m-auto w-[32rem] max-w-[calc(100vw-2*var(--e-4))] p-(--e-6) celular:p-(--e-5)",
        "rounded-(--raio) border border-ceu-600 bg-noite-800 text-marfim backdrop:bg-noite-950/80",
      ].join(" ")}
    >
      <h2 id={idTitulo} className="m-0 font-titulo font-semibold text-[1.5rem] leading-[1.2]">
        {titulo}
      </h2>
      <p id={idTexto} className="mt-(--e-3) mb-0 text-texto-2 leading-[1.5]">
        {texto}
      </p>

      {!ocultarNota && (
        <div className="mt-(--e-4) p-(--e-3) rounded-(--raio) border border-ceu-600 bg-noite-900 grid gap-(--e-2)">
          <label htmlFor={idNota} className={`${ROTULO} text-[0.875rem] text-ambar`}>
            Nota interna (nunca enviada ao usuário)
          </label>
          <textarea
            id={idNota}
            rows={3}
            value={nota}
            readOnly={enviando}
            placeholder="Registro opcional para a auditoria interna…"
            className={`${ENTRADA_DE_TEXTO} resize-y`}
            onChange={(evento) => {
              definirNota(evento.target.value);
            }}
          />
        </div>
      )}

      {erro !== null && erro !== "" && (
        <p id={idErro} role="alert" className={`${ERRO_DE_CAMPO} mt-(--e-3)`}>
          {erro}
        </p>
      )}

      <div className="mt-(--e-5) flex flex-wrap justify-end gap-(--e-3)">
        <button
          ref={cancelar}
          type="button"
          className={BOTAO_SECUNDARIO_SEM_MARGEM}
          aria-disabled={enviando ? true : undefined}
          onClick={seDisponivel(enviando, fecharESair)}
        >
          Cancelar
        </button>
        <button
          type="button"
          className={perigosa ? BOTAO_PERIGO : BOTAO_PRIMARIO}
          aria-disabled={enviando ? true : undefined}
          onClick={seDisponivel(enviando, () => {
            aoConfirmar(ocultarNota ? undefined : nota);
          })}
        >
          {acao}
        </button>
      </div>
    </dialog>
  );
}
