/** O pedaço do roteador de dados que basta para saber se a localização mudou. */
interface RoteadorObservavel {
  readonly state: { readonly location: unknown };
  subscribe(aoMudar: (estado: { readonly location: unknown }) => void): () => void;
}

let houveNavegacao = false;

/**
 * Passa a observar o roteador da casca: a primeira troca de localização marca que este documento
 * já navegou. A key do React Router não serve para isso: ela fica no history.state e sobrevive ao
 * recarregar, e a carga depois de um F5 pareceria uma chegada por link. Recomeça do zero a cada
 * roteador (um por documento; nos testes, um por teste).
 */
export function acompanharNavegacao(roteador: RoteadorObservavel): () => void {
  houveNavegacao = false;
  const inicial = roteador.state.location;
  return roteador.subscribe((estado) => {
    if (estado.location !== inicial) {
      houveNavegacao = true;
    }
  });
}

/** Se o documento já trocou de tela desde a carga (falso na primeira carga e depois de recarregar). */
export function houveNavegacaoNoDocumento(): boolean {
  return houveNavegacao;
}
