import { type KeyboardEvent, useId, useLayoutEffect, useRef, useState } from "react";
import {
  BOTAO_PERIGO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  BOTAO_TEXTO,
  INDISPONIVEL_EM_ALTO_CONTRASTE,
  seDisponivel,
} from "../componentes/estilos";
import { ENCONTRO } from "./textos";

export interface PropsSairDoEncontro {
  enviando?: boolean;
  aoConfirmar: () => void;
}

/** Confirmação em linha antes da saída unilateral que leva diretamente à decisão. */
export function SairDoEncontro({ enviando = false, aoConfirmar }: PropsSairDoEncontro) {
  const [confirmando, definirConfirmando] = useState(false);
  const refSair = useRef<HTMLButtonElement>(null);
  const devolverFocoRef = useRef(false);
  const confirmacaoId = useId();
  const textoId = useId();
  const aberta = confirmando;
  const indisponivel = enviando ? true : undefined;

  useLayoutEffect(() => {
    if (!aberta && devolverFocoRef.current) {
      devolverFocoRef.current = false;
      refSair.current?.focus();
    }
  }, [aberta]);

  function fecharDevolvendoFoco() {
    if (enviando) {
      return;
    }
    devolverFocoRef.current = true;
    definirConfirmando(false);
  }

  function aoTeclar(evento: KeyboardEvent) {
    if (evento.key === "Escape" && aberta && !enviando) {
      evento.stopPropagation();
      fecharDevolvendoFoco();
    }
  }

  return (
    <div className="grid gap-(--e-2)">
      <button
        ref={refSair}
        type="button"
        className={`${BOTAO_TEXTO} aria-disabled:opacity-70 aria-disabled:cursor-progress ${INDISPONIVEL_EM_ALTO_CONTRASTE}`}
        aria-expanded={aberta}
        aria-controls={aberta ? confirmacaoId : undefined}
        aria-disabled={indisponivel}
        onClick={seDisponivel(enviando, () => {
          definirConfirmando((atual) => !atual);
        })}
        onKeyDown={aoTeclar}
      >
        {ENCONTRO.sair}
      </button>
      {aberta && (
        <div
          id={confirmacaoId}
          role="group"
          aria-labelledby={textoId}
          className="grid gap-(--e-3) p-(--e-4) border border-ceu-600 rounded-(--raio) bg-noite-900"
          onKeyDown={aoTeclar}
        >
          <p className="m-0 text-texto-2 max-w-[40ch]" id={textoId}>
            {ENCONTRO.confirmarSaida}
          </p>
          <div className="flex flex-wrap gap-(--e-2)">
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-disabled={indisponivel}
              onClick={fecharDevolvendoFoco}
            >
              {ENCONTRO.continuar}
            </button>
            <button
              type="button"
              className={BOTAO_PERIGO}
              aria-disabled={indisponivel}
              onClick={seDisponivel(enviando, aoConfirmar)}
            >
              {enviando ? ENCONTRO.saindo : ENCONTRO.sairAgora}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
