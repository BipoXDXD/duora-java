import { useId } from "react";
import type { VisaoEncontro } from "../dominio/visao";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM, seDisponivel } from "../componentes/estilos";
import { TEXTOS } from "../dominio/textos";
import { ENCONTRO } from "./textos";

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
  if (pedido.deVoce) {
    return (
      <p className="m-0 text-texto-2 text-[0.9375rem]">
        {ENCONTRO.pediuParaEncerrar(nomeParceiro || TEXTOS.outraPessoaNoMeio)}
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
        {ENCONTRO.querEncerrar(nomeParceiro || TEXTOS.outraPessoa)}
      </p>
      <div className="flex flex-wrap gap-(--e-2)">
        <button
          type="button"
          className={BOTAO_PRIMARIO}
          aria-disabled={indisponivel}
          onClick={seDisponivel(enviando, aoAceitar)}
        >
          {ENCONTRO.encerrar}
        </button>
        <button
          type="button"
          className={BOTAO_SECUNDARIO_SEM_MARGEM}
          aria-disabled={indisponivel}
          onClick={seDisponivel(enviando, aoRecusar)}
        >
          {ENCONTRO.continuar}
        </button>
      </div>
    </div>
  );
}
