import type { ReactElement } from "react";
import type { Visao } from "../dominio/visao";
import { AcoesDeSeguranca } from "../moderacao/AcoesDeSeguranca";
import type { ClipeDeVoz } from "../voz/clipe/ClipeDeVoz";
import { Cronometro } from "./Cronometro";
import { FotoDoPar } from "./FotoDoPar";
import { TELA } from "./textosDaConversa";

export interface PropsCabecalhoDoEncontro {
  visao: Visao;
  enviandoSaida?: boolean;
  clipe?: ClipeDeVoz;
  aoRegistrarDenuncia?: () => void;
  aoSair: () => void;
  aoDenunciar: () => void;
  aoBloquear: () => void;
  aoAvisar: (texto: string) => void;
}

/** Barra fixa no topo do encontro com foto borrada do par, cronômetro e ações de segurança. */
export function CabecalhoDoEncontro({
  visao,
  enviandoSaida = false,
  clipe,
  aoRegistrarDenuncia,
  aoSair,
  aoDenunciar,
  aoBloquear,
  aoAvisar,
}: PropsCabecalhoDoEncontro): ReactElement {
  const { parceiro, encontro } = visao;
  const apelido = parceiro?.nome ?? TELA.essaPessoa;
  const encontroId = encontro?.id ?? "";

  return (
    <header
      className="flex flex-wrap items-center justify-between gap-(--e-3) border-b border-ceu-600/50 bg-noite-900 px-(--e-5) py-(--e-3) celular:px-(--e-4)"
      aria-label={TELA.cabecalho}
    >
      <div className="flex flex-wrap items-center gap-(--e-3)">
        {parceiro ? (
          <>
            <FotoDoPar parceiro={parceiro} />
            <span className="font-semibold text-marfim">{parceiro.nome}</span>
          </>
        ) : (
          <span className="text-texto-2">{TELA.aguardando}</span>
        )}
        <Cronometro key={visao.voce.assento} encontro={encontro} aoAvisar={aoAvisar} />
      </div>

      <AcoesDeSeguranca
        contexto={{ tipo: "ENCONTRO", id: encontroId }}
        apelido={apelido}
        saindo={enviandoSaida}
        clipe={clipe}
        aoRegistrarDenuncia={aoRegistrarDenuncia}
        aoSair={aoSair}
        aoDenunciar={aoDenunciar}
        aoBloquear={aoBloquear}
      />
    </header>
  );
}
