import { type ReactElement, useState } from "react";
import { type ContextoDenuncia } from "../api/moderacao";
import { BOTAO_TEXTO } from "../componentes/estilos";
import { SairDoEncontro } from "../encontro/SairDoEncontro";
import { BloquearDialogo } from "./BloquearDialogo";
import { DenunciarDialogo } from "./DenunciarDialogo";
import type { ClipeDeVoz } from "../voz/clipe/ClipeDeVoz";

export interface PropsAcoesDeSeguranca {
  contexto: ContextoDenuncia;
  apelido: string;
  saindo?: boolean;
  confirmarSaida?: boolean;
  clipe?: ClipeDeVoz;
  aoRegistrarDenuncia?: () => void;
  aoSair: () => void;
  aoDenunciar?: () => void;
  aoBloquear?: () => void;
}

/** Ações de saída, denúncia e bloqueio sempre visíveis no topo do encontro e da decisão. */
export function AcoesDeSeguranca({
  contexto,
  apelido,
  saindo = false,
  confirmarSaida = true,
  clipe,
  aoRegistrarDenuncia,
  aoSair,
  aoDenunciar,
  aoBloquear,
}: PropsAcoesDeSeguranca): ReactElement {
  const [dialogoAberto, definirDialogoAberto] = useState<"DENUNCIA" | "BLOQUEIO" | null>(null);

  return (
    <>
      <div className="flex flex-wrap items-center gap-(--e-4)" role="group" aria-label="Ações de segurança">
        {confirmarSaida ? (
          <SairDoEncontro enviando={saindo} aoConfirmar={aoSair} />
        ) : (
          <button type="button" className={BOTAO_TEXTO} onClick={aoSair}>
            Sair
          </button>
        )}
        <button
          type="button"
          className={BOTAO_TEXTO}
          onClick={() => {
            definirDialogoAberto("DENUNCIA");
          }}
        >
          Denunciar
        </button>
        <button
          type="button"
          className={BOTAO_TEXTO}
          onClick={() => {
            definirDialogoAberto("BLOQUEIO");
          }}
        >
          Bloquear
        </button>
      </div>
      <DenunciarDialogo
        aberto={dialogoAberto === "DENUNCIA"}
        contexto={contexto}
        clipe={clipe}
        aoRegistrar={aoRegistrarDenuncia}
        aoConcluir={aoDenunciar}
        aoFechar={() => {
          definirDialogoAberto(null);
        }}
      />
      <BloquearDialogo
        aberto={dialogoAberto === "BLOQUEIO"}
        apelido={apelido}
        contexto={contexto}
        aoConcluir={aoBloquear}
        aoFechar={() => {
          definirDialogoAberto(null);
        }}
      />
    </>
  );
}
