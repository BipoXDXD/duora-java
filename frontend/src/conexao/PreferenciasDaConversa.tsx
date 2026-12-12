import { useId, useRef, useState, type ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../componentes/estilos";
import type { Canal } from "../eventos/canal";
import { usePreferenciasDaConversa } from "./useConversa";
import { OPCOES_DA_CONVERSA as TEXTOS } from "./textos";

/** Divulgação simples: Tab alcança controles nativos, Escape devolve o foco ao botão. */
export function PreferenciasDaConversa({ id, eventos }: { id: string; eventos: Canal }): ReactElement {
  const preferencias = usePreferenciasDaConversa(id, eventos);
  const [aberta, definirAberta] = useState(false);
  const botao = useRef<HTMLButtonElement>(null);
  const grupoId = useId();
  const avisosId = useId();
  const indisponivel = preferencias.resumo === undefined || preferencias.ocupada;
  function fechar() {
    definirAberta(false);
    botao.current?.focus();
  }
  return (
    <div
      className="grid gap-(--e-3) justify-items-start"
      onKeyDown={(evento) => {
        if (evento.key === "Escape" && aberta) {
          evento.preventDefault();
          evento.stopPropagation();
          fechar();
        }
      }}
    >
      <button
        ref={botao}
        type="button"
        aria-expanded={aberta}
        aria-controls={grupoId}
        className={BOTAO_SECUNDARIO_SEM_MARGEM}
        onClick={() => {
          definirAberta((atual) => !atual);
        }}
      >
        {TEXTOS.botao}
      </button>
      {aberta && (
        <div id={grupoId} role="group" aria-label={TEXTOS.rotulo} className="grid gap-(--e-3) justify-items-start">
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={indisponivel || undefined}
            onClick={() => {
              if (!indisponivel)
                void preferencias.alterar("oculta", !preferencias.resumo?.oculta).then((ok) => {
                  if (ok) fechar();
                });
            }}
          >
            {preferencias.resumo?.oculta ? TEXTOS.mostrar : TEXTOS.ocultar}
          </button>
          <label htmlFor={avisosId} className="inline-flex items-center gap-(--e-3) min-h-[44px]">
            <input
              id={avisosId}
              type="checkbox"
              role="switch"
              checked={preferencias.resumo?.avisos ?? true}
              aria-disabled={indisponivel || undefined}
              onChange={(evento) => {
                if (!indisponivel) void preferencias.alterar("avisos", evento.currentTarget.checked);
              }}
            />
            {TEXTOS.avisos}
          </label>
          <p className={DICA}>{TEXTOS.explicacao}</p>
          {preferencias.resumo === undefined && <p className={DICA}>{TEXTOS.carregando}</p>}
        </div>
      )}
      {preferencias.erro !== null && (
        <p role="alert" className={DICA}>
          {preferencias.erro}
        </p>
      )}
    </div>
  );
}
