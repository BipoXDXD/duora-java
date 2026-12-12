import { useEffect, useId, useRef, type ReactElement, type SyntheticEvent } from "react";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM } from "../componentes/estilos";
import { AVISO_DE_SAIDA } from "./textosDaConversa";

export interface PropsAvisoDeSaida {
  link: { url: string; dominio: string } | null;
  aoFechar: () => void;
  aoDenunciarLink?: () => void;
}

function urlSegura(url: string): string | null {
  return /^https?:\/\//i.test(url) ? url : null;
}

/** Confirmação antes de abrir um link externo enviado no chat, sem prévia nem navegação automática. */
export function AvisoDeSaida({ link, aoFechar, aoDenunciarLink }: PropsAvisoDeSaida): ReactElement {
  const dialogo = useRef<HTMLDialogElement>(null);
  const voltar = useRef<HTMLButtonElement>(null);
  const origem = useRef<HTMLElement | null>(null);
  const aberto = link !== null;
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
      voltar.current?.focus();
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

  const destino = link !== null ? urlSegura(link.url) : null;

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
        {AVISO_DE_SAIDA.titulo}
      </h2>
      {link !== null && (
        <>
          <p id={idDoTexto} className="mt-(--e-3) mb-0 text-texto-2 leading-[1.5]">
            {AVISO_DE_SAIDA.levaPara} <strong>{link.dominio}</strong>.
          </p>
          <div className="mt-(--e-6) flex flex-wrap justify-end gap-(--e-3)">
            <button ref={voltar} type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={aoFechar}>
              {AVISO_DE_SAIDA.voltar}
            </button>
            {aoDenunciarLink !== undefined && (
              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                onClick={() => {
                  aoFechar();
                  aoDenunciarLink();
                }}
              >
                {AVISO_DE_SAIDA.denunciar}
              </button>
            )}
            {destino !== null && (
              <a
                href={destino}
                target="_blank"
                rel="noopener noreferrer nofollow ugc"
                className={`${BOTAO_PRIMARIO} inline-flex items-center no-underline`}
                onClick={aoFechar}
              >
                {AVISO_DE_SAIDA.abrir(link.dominio)}
              </a>
            )}
          </div>
        </>
      )}
    </dialog>
  );
}
