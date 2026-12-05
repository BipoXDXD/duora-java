/** O pedaço do roteador de dados que basta para saber se a localização mudou. */
interface RoteadorObservavel {
  readonly state: { readonly location: unknown };
  subscribe(aoMudar: (estado: { readonly location: unknown }) => void): () => void;
}

const CHAVE_CHEGADA_POR_RECARGA = "duora:chegada-por-recarga";

let houveNavegacao = false;

function pathnameDaLocalizacao(localizacao: unknown): string | null {
  if (typeof localizacao === "object" && localizacao !== null && "pathname" in localizacao) {
    const { pathname } = localizacao;
    return typeof pathname === "string" ? pathname : null;
  }
  return null;
}

function lerELimparChegadaPorRecarga(): string | null {
  if (typeof sessionStorage === "undefined") {
    return null;
  }
  try {
    const destino = sessionStorage.getItem(CHAVE_CHEGADA_POR_RECARGA);
    if (destino !== null) {
      sessionStorage.removeItem(CHAVE_CHEGADA_POR_RECARGA);
    }
    return destino;
  } catch {
    return null;
  }
}

/**
 * Registra o pathname de destino antes de uma recarga forçada do documento por política de
 * segurança (redirectDocument), permitindo preservar o foco na chegada do novo documento sem
 * afetar F5 ou abertura direta.
 */
export function marcarNavegacaoEntreDocumentos(pathname: string): void {
  if (typeof sessionStorage === "undefined") {
    return;
  }
  try {
    sessionStorage.setItem(CHAVE_CHEGADA_POR_RECARGA, pathname);
  } catch {
    // Armazenamento indisponível não impede a navegação.
  }
}

/**
 * Passa a observar o roteador da casca: a primeira troca de localização (ou chegada recém-marcada
 * por redirectDocument no mesmo pathname) marca que este documento navegou. A key do React Router
 * não serve para isso: ela fica no history.state e sobrevive ao recarregar, e a carga depois de
 * um F5 pareceria uma chegada por link. Recomeça do zero a cada roteador (um por documento; nos
 * testes, um por teste).
 */
export function acompanharNavegacao(roteador: RoteadorObservavel): () => void {
  const inicial = roteador.state.location;
  const destinoRecarga = lerELimparChegadaPorRecarga();
  houveNavegacao = destinoRecarga !== null && destinoRecarga === pathnameDaLocalizacao(inicial);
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
