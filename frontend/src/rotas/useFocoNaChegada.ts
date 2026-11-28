import { useEffect, useEffectEvent, type RefObject } from "react";
import { useLocation } from "react-router";

/**
 * Na chegada a uma tela da casca por navegação interna (não na primeira carga do documento), leva o
 * foco ao título quando ele se perdeu: o botão ou o link que levou até aqui saiu de cena com a tela
 * anterior e o foco caiu no body. Foco que ainda está num controle (fora da tela trocada) fica onde
 * está. O título precisa de tabIndex={-1}.
 */
export function useFocoNaChegada(titulo: RefObject<HTMLElement | null>): void {
  const { key } = useLocation();
  const aoChegar = useEffectEvent(() => {
    // "default" é a entrada da primeira carga: o leitor já começa do topo da página.
    if (key === "default") {
      return;
    }
    const ativo = document.activeElement;
    if (ativo === null || ativo === document.body) {
      titulo.current?.focus();
    }
  });
  useEffect(() => {
    aoChegar();
  }, []);
}
