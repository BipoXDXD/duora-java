import { useId } from "react";
import type { VisaoEncontro } from "../dominio/visao";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM, seDisponivel } from "../componentes/estilos";

export interface PropsPedidoDeEncerrar {
  pedido: VisaoEncontro["pedidoDeEncerrar"] | undefined;
  nomeParceiro: string | null | undefined;
  enviando?: boolean;
  aoAceitar: () => void;
  aoRecusar: () => void;
}

/** Exibe o pedido de encerramento em comum acordo e permite aceitar ou continuar no encontro. */
export function PedidoDeEncerrar({
  pedido,
  nomeParceiro,
  enviando = false,
  aoAceitar,
  aoRecusar,
}: PropsPedidoDeEncerrar) {
  const tituloId = useId();
  if (!pedido) {
    return null;
  }
  const parceiro = nomeParceiro && nomeParceiro.length > 0 ? nomeParceiro : "A outra pessoa";
  if (pedido.deVoce) {
    return (
      <p className="m-0 text-texto-2 text-[0.9375rem]">
        Você pediu para encerrar agora. Esperando {parceiro} responder.
      </p>
    );
  }
  const indisponivel = enviando ? true : undefined;
  return (
    <div
      className="grid gap-(--e-3) p-(--e-4) border border-ceu-600 rounded-(--raio) bg-noite-900"
      role="group"
      aria-labelledby={tituloId}
    >
      <p className="m-0 text-marfim" id={tituloId}>
        {parceiro} quer encerrar o encontro agora.
      </p>
      <div className="flex flex-wrap gap-(--e-2)">
        <button
          type="button"
          className={BOTAO_PRIMARIO}
          aria-disabled={indisponivel}
          onClick={seDisponivel(enviando, aoAceitar)}
        >
          Encerrar
        </button>
        <button
          type="button"
          className={BOTAO_SECUNDARIO_SEM_MARGEM}
          aria-disabled={indisponivel}
          onClick={seDisponivel(enviando, aoRecusar)}
        >
          Continuar
        </button>
      </div>
    </div>
  );
}
