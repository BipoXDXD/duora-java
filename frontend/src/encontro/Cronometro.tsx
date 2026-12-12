import { useEffect, useEffectEvent, useRef, useState } from "react";
import type { VisaoEncontro } from "../dominio/visao";
import { ENCONTRO } from "./textos";

const INSTANT = /^\d{4}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\d|3[01])T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,9})?Z$/;

function fimValido(valor: unknown): number | null {
  if (typeof valor !== "string" || !INSTANT.test(valor)) return null;
  const fim = Date.parse(valor);
  // Date.parse normaliza datas como 30 de fevereiro; elas não são um Instant válido.
  return Number.isFinite(fim) && new Date(fim).toISOString().slice(0, 19) === valor.slice(0, 19) ? fim : null;
}

function minutosRestantes(fim: number): number {
  // O clock local é informativo: o servidor autoriza o aviso e decide o encerramento.
  return Math.max(0, Math.min(5, Math.ceil((fim - Date.now()) / 60_000)));
}

function Contagem({ fim, aoIniciar }: { fim: number; aoIniciar: () => void }) {
  const [minutos, atualizarMinutos] = useState(() => minutosRestantes(fim));
  const anunciar = useEffectEvent(aoIniciar);

  useEffect(() => {
    let ativo = true;
    const atualizar = () => {
      if (ativo) atualizarMinutos(minutosRestantes(fim));
    };
    const aoVoltar = () => {
      if (!document.hidden) atualizar();
    };
    anunciar();
    const relogio = setInterval(atualizar, 1_000);
    document.addEventListener("visibilitychange", aoVoltar);
    return () => {
      ativo = false;
      clearInterval(relogio);
      document.removeEventListener("visibilitychange", aoVoltar);
    };
  }, [fim]);

  return (
    <p role="timer" aria-live="off" className="m-0 text-texto-2 text-[0.875rem] tabular-nums">
      {ENCONTRO.restante(String(minutos))}
    </p>
  );
}

/** O escopo é a pessoa no encontro ativo; o consumidor desmonta ao perder a sessão. */
export function Cronometro({
  encontro,
  aoAvisar,
}: {
  encontro: VisaoEncontro | null | undefined;
  aoAvisar: (texto: string) => void;
}) {
  const avisado = useRef<string | null>(null);
  const fim = fimValido(encontro?.terminaEm);
  if (encontro?.avisoFinal !== true || typeof encontro.id !== "string" || !encontro.id || fim === null) {
    return null;
  }
  const id = encontro.id;
  return (
    <Contagem
      key={`${id}:${String(fim)}`}
      fim={fim}
      aoIniciar={() => {
        if (avisado.current === id) return;
        avisado.current = id;
        aoAvisar(ENCONTRO.faltam5);
      }}
    />
  );
}
