// Posters de fallback do cenário (crepusculo e noite) para quando WebGL2 não está disponível.

import type { CenarioFront } from "../cenario/tipos";
import type { Momento } from "../dominio/dados";

const MOMENTOS: readonly Momento[] = ["crepusculo", "noite"];

function carregar(url: string): Promise<void> {
  return new Promise((resolve, reject) => {
    const imagem = new Image();
    imagem.addEventListener(
      "load",
      () => {
        resolve();
      },
      { once: true },
    );
    imagem.addEventListener(
      "error",
      () => {
        reject(new Error(`Poster indisponível: ${url}`));
      },
      { once: true },
    );
    imagem.src = url;
  });
}

export function urlsDosPosters(c: CenarioFront): string[] {
  return MOMENTOS.map((momento) => c.urlPoster(momento));
}

export async function prepararCeuPintado(c: CenarioFront): Promise<boolean> {
  try {
    await Promise.all(urlsDosPosters(c).map(carregar));
    return true;
  } catch {
    return false;
  }
}
