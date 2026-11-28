// O convite privado aberto sem sessão (H3): o token fica neste aparelho por 1 hora, enquanto a pessoa
// entra ou termina o cadastro, e sai ao ser usado, ao vencer ou no "Sair". Todo acesso ao
// localStorage passa por try/catch: navegação privada, cota cheia ou armazenamento bloqueado viram
// "sem convite guardado", nunca um erro na tela.

const CAMINHO_DO_CONVITE = "/convite";

export const CHAVE = "duora.convitePendente";

export const VALIDADE_MS = 3_600_000;

interface ConviteGuardado {
  token: string;
  guardadoEm: number;
}

/**
 * Lê o token de #convite= e tira o fragmento da barra de endereço (o replaceState não dispara
 * hashchange). Só em /convite: nas outras telas o fragmento é âncora e fica. A casca chama uma vez,
 * antes do primeiro render e fora do React.
 */
export function lerConviteDoLink(local: Location, historia: History): string | null {
  if (local.pathname !== CAMINHO_DO_CONVITE) {
    return null;
  }
  const token = new URLSearchParams(local.hash.slice(1)).get("convite");
  if (local.hash) {
    historia.replaceState(null, "", local.pathname + local.search);
  }
  return token || null;
}

export function guardarConvitePendente(token: string, agora: number): void {
  const guardado: ConviteGuardado = { token, guardadoEm: agora };
  try {
    localStorage.setItem(CHAVE, JSON.stringify(guardado));
  } catch {
    // Sem armazenamento, o convite vale só nesta visita: a pessoa abre o link de novo depois de entrar.
  }
}

export function esquecerConvitePendente(): void {
  try {
    localStorage.removeItem(CHAVE);
  } catch {
    // Nada guardado que se possa apagar.
  }
}

/** O token guardado e ainda válido; o vencido ou malformado sai do armazenamento. */
function lerGuardado(agora: number): string | null {
  let bruto: string | null;
  try {
    bruto = localStorage.getItem(CHAVE);
  } catch {
    return null;
  }
  if (bruto === null) {
    return null;
  }
  const guardado = decodificar(bruto);
  if (guardado === null || agora - guardado.guardadoEm >= VALIDADE_MS) {
    esquecerConvitePendente();
    return null;
  }
  return guardado.token;
}

function decodificar(bruto: string): ConviteGuardado | null {
  try {
    const valor: unknown = JSON.parse(bruto);
    if (
      typeof valor === "object" &&
      valor !== null &&
      "token" in valor &&
      "guardadoEm" in valor &&
      typeof valor.token === "string" &&
      valor.token !== "" &&
      typeof valor.guardadoEm === "number"
    ) {
      return { token: valor.token, guardadoEm: valor.guardadoEm };
    }
    return null;
  } catch {
    return null;
  }
}

/** O convite guardado e válido, sem gastá-lo: o prazo segue contando da primeira guarda. */
export function lerConvitePendente(agora: number): string | null {
  return lerGuardado(agora);
}

/** Há convite guardado e válido; não o gasta. */
export function haConvitePendente(agora: number): boolean {
  return lerGuardado(agora) !== null;
}

/** Entrega o convite guardado e válido e o apaga: a segunda chamada devolve null. */
export function tomarConvitePendente(agora: number): string | null {
  const token = lerGuardado(agora);
  if (token !== null) {
    esquecerConvitePendente();
  }
  return token;
}
