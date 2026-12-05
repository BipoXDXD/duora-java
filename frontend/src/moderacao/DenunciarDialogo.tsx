import { type ReactElement, type RefObject, type SyntheticEvent, useEffect, useId, useRef, useState } from "react";
import { type ContextoDenuncia, denunciar, type MotivoDenuncia } from "../api/moderacao";
import { ErroHttp } from "../api/http";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, ERRO_DE_CAMPO, seDisponivel } from "../componentes/estilos";

export interface PropsDenunciarDialogo {
  aberto: boolean;
  contexto: ContextoDenuncia;
  aoConcluir?: () => void;
  aoFechar: () => void;
}

const MOTIVOS: ReadonlyArray<{ valor: MotivoDenuncia; rotulo: string }> = [
  { valor: "PARECE_MENOR", rotulo: "Parece menor de idade" },
  { valor: "IMAGEM_SENSIVEL", rotulo: "Imagem sensível" },
  { valor: "ASSEDIO", rotulo: "Assédio ou ofensa" },
  { valor: "SPAM_OU_GOLPE", rotulo: "Spam ou golpe" },
  { valor: "OUTRO", rotulo: "Outro" },
];

const LIMITE_DETALHE = 500;

function ConteudoDenuncia({
  idDoTexto,
  cancelarRef,
  contexto,
  aoConcluir,
  aoCancelar,
}: {
  idDoTexto: string;
  cancelarRef: RefObject<HTMLButtonElement | null>;
  contexto: ContextoDenuncia;
  aoConcluir?: () => void;
  aoCancelar: () => void;
}): ReactElement {
  const [motivo, definirMotivo] = useState<MotivoDenuncia | null>(null);
  const [detalhe, definirDetalhe] = useState("");
  const [enviando, definirEnviando] = useState(false);
  const [erro, definirErro] = useState("");
  const grupoMotivoId = useId();
  const detalheId = useId();
  const erroId = useId();

  const indisponivel = motivo === null || enviando || Array.from(detalhe.trim()).length > LIMITE_DETALHE;

  async function enviar() {
    if (indisponivel) {
      return;
    }
    definirEnviando(true);
    definirErro("");
    try {
      await denunciar({
        motivo,
        detalhe: detalhe.trim() || undefined,
        contexto,
      });
      aoCancelar();
      aoConcluir?.();
    } catch (e) {
      if (e instanceof ErroHttp && e.mensagem) {
        definirErro(e.mensagem);
      } else {
        definirErro("Não foi possível enviar a denúncia agora. Tente de novo.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <>
      <p id={idDoTexto} className="mt-(--e-2) mb-0 text-texto-2 leading-[1.5]">
        {contexto.tipo === "CONEXAO" || contexto.tipo === "MENSAGEM_CONEXAO"
          ? "A denúncia será registrada para análise. A outra pessoa não recebe o motivo nem os detalhes."
          : "A denúncia encerra o encontro na hora sem avisar a outra pessoa por que terminou."}
      </p>
      <fieldset aria-labelledby={grupoMotivoId} className="mt-(--e-4) m-0 border-0 p-0">
        <legend id={grupoMotivoId} className="mb-(--e-2) font-semibold text-marfim">
          Motivo
        </legend>
        <div className="grid gap-(--e-2)">
          {MOTIVOS.map((item) => (
            <label
              key={item.valor}
              className="flex items-center gap-(--e-3) rounded-(--raio) border border-ceu-600/70 px-(--e-3) py-(--e-2) cursor-pointer hover:border-ceu-400"
            >
              <input
                type="radio"
                name={grupoMotivoId}
                value={item.valor}
                checked={motivo === item.valor}
                onChange={() => {
                  definirMotivo(item.valor);
                  definirErro("");
                }}
                className="h-[18px] w-[18px] accent-ambar cursor-pointer"
              />
              <span>{item.rotulo}</span>
            </label>
          ))}
        </div>
      </fieldset>
      <div className="mt-(--e-4) grid gap-(--e-1)">
        <label htmlFor={detalheId} className="text-[0.9375rem] text-texto-2">
          Detalhes opcionais (até {LIMITE_DETALHE} caracteres)
        </label>
        <textarea
          id={detalheId}
          rows={3}
          value={detalhe}
          onChange={(evento) => {
            const valor = evento.target.value;
            definirDetalhe(valor);
            if (Array.from(valor.trim()).length > LIMITE_DETALHE) {
              definirErro(`O detalhe pode ter até ${String(LIMITE_DETALHE)} caracteres.`);
            } else {
              definirErro("");
            }
          }}
          aria-describedby={erro ? erroId : undefined}
          className="w-full rounded-(--raio) border border-ceu-600 bg-noite-950 p-(--e-3) text-marfim focus:border-ambar focus:outline-2 focus:outline-ambar"
        />
      </div>
      <p id={erroId} role="alert" aria-live="polite" className={`${ERRO_DE_CAMPO} mt-(--e-2)`}>
        {erro}
      </p>
      <div className="mt-(--e-5) flex flex-wrap justify-end gap-(--e-3)">
        <button ref={cancelarRef} type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={aoCancelar}>
          Cancelar
        </button>
        <button
          type="button"
          className={BOTAO_PERIGO}
          aria-disabled={indisponivel ? true : undefined}
          onClick={seDisponivel(indisponivel, () => {
            void enviar();
          })}
        >
          {enviando ? "Enviando…" : "Enviar denúncia"}
        </button>
      </div>
    </>
  );
}

/** Diálogo acessível de denúncia com seleção obrigatória de motivo e contexto no servidor. */
export function DenunciarDialogo({ aberto, contexto, aoConcluir, aoFechar }: PropsDenunciarDialogo): ReactElement {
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
        "m-auto w-[30rem] max-w-[calc(100vw-2*var(--e-4))] p-(--e-6) celular:p-(--e-5)",
        "rounded-(--raio) border border-ceu-600 bg-noite-800 text-marfim backdrop:bg-noite-950/80",
      ].join(" ")}
    >
      <h2 id={idDoTitulo} className="m-0 font-titulo font-semibold text-[1.5rem] leading-[1.2]">
        Denunciar comportamento
      </h2>
      {aberto && (
        <ConteudoDenuncia
          idDoTexto={idDoTexto}
          cancelarRef={cancelarRef}
          contexto={contexto}
          aoConcluir={aoConcluir}
          aoCancelar={aoFechar}
        />
      )}
    </dialog>
  );
}
