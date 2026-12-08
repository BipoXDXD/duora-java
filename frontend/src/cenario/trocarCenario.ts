import { useEffect, useEffectEvent, useState } from "react";
import { carregarCenario } from "./carregar";
import type { CenarioFront } from "./tipos";

const ID_VALIDO = /^[a-z0-9-]+$/;

/**
 * Mantém o CenarioFront ativo sincronizado com `cenarioDaVisao`. Quando a visão informa outro
 * cenário (ex.: entrada por convite ou encontro sorteado em `praia`), baixa os contratos do novo
 * cenário sem bloquear a renderização e notifica `aoTrocar`.
 */
export function useTrocaDeCenario(
  cenarioInicial: CenarioFront,
  cenarioDaVisao: string | undefined,
  carregar: (id: string) => Promise<CenarioFront> = carregarCenario,
  aoTrocar?: (novo: CenarioFront) => void,
): { cenarioAtual: CenarioFront; aguardandoTroca: boolean } {
  const [cenarioAtual, setCenarioAtual] = useState(cenarioInicial);
  const [idComFalha, setIdComFalha] = useState<string | null>(null);
  const notificarTroca = useEffectEvent((novo: CenarioFront) => {
    aoTrocar?.(novo);
  });

  const destino =
    cenarioDaVisao !== undefined &&
    ID_VALIDO.test(cenarioDaVisao) &&
    cenarioDaVisao !== cenarioAtual.id &&
    cenarioDaVisao !== idComFalha
      ? cenarioDaVisao
      : null;

  useEffect(() => {
    if (destino === null) {
      return;
    }
    let cancelado = false;
    void carregar(destino)
      .then((novo) => {
        if (cancelado) {
          return;
        }
        setIdComFalha(null);
        notificarTroca(novo);
        setCenarioAtual(novo);
      })
      .catch((erro: unknown) => {
        if (!cancelado) {
          console.error("Não foi possível trocar para o cenário:", erro);
          setIdComFalha(destino);
        }
      });
    return () => {
      cancelado = true;
    };
  }, [destino, carregar]);

  return {
    cenarioAtual,
    aguardandoTroca: destino !== null,
  };
}
