import { useEffect, useEffectEvent, type RefObject } from "react";
import { houveNavegacaoNoDocumento } from "./navegacaoNoDocumento";

/**
 * Na chegada a uma tela da casca por navegação interna (não na primeira carga do documento nem
 * depois de recarregar), leva o foco ao título quando ele se perdeu: o botão ou o link que levou até
 * aqui saiu de cena com a tela anterior e o foco caiu no body. Foco que ainda está num controle (fora
 * da tela trocada) fica onde está, por desenho. O título precisa de tabIndex={-1}.
 */
export function useFocoNaChegada(titulo: RefObject<HTMLElement | null>): void {
  const aoChegar = useEffectEvent(() => {
    // Na carga do documento o leitor já começa do topo da página.
    if (!houveNavegacaoNoDocumento()) {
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
