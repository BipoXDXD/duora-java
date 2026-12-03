import { Fragment, type ReactElement } from "react";
import type { SegmentoMensagem } from "../api/chat";

export interface PropsMensagemComLinks {
  segmentos: SegmentoMensagem[];
  aoClicarLink: (link: { url: string; dominio: string }) => void;
}

/** Renderiza texto escapado e transforma links seguros em botões que abrem o aviso de saída. */
export function MensagemComLinks({ segmentos, aoClicarLink }: PropsMensagemComLinks): ReactElement {
  return (
    <p className="m-0 whitespace-pre-wrap break-words leading-[1.45]">
      {segmentos.map((segmento, indice) => {
        if (segmento.tipo === "LINK" && segmento.url !== null && segmento.dominio !== null) {
          const url = segmento.url;
          const dominio = segmento.dominio;
          return (
            <button
              key={`${String(indice)}-${url}`}
              type="button"
              className="inline p-0 border-0 [background:none] text-ambar underline underline-offset-3 cursor-pointer [font:inherit]"
              onClick={() => {
                aoClicarLink({ url, dominio });
              }}
            >
              <strong>{dominio}</strong>
            </button>
          );
        }
        return <Fragment key={indice}>{segmento.texto}</Fragment>;
      })}
    </p>
  );
}
