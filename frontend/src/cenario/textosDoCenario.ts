// O cenário em outro idioma: cenario.json com os textos trocados pelos de textos.<idioma>.json, que
// repete só os caminhos de texto. Faltar ou sobrar um deles é erro, para nada ficar em português.

import { ErroCenario } from "./tipos";

/** Os caminhos do cenario.json que a pessoa lê; o resto são ids, medidas e nomes de arquivo. */
const CAMINHO_DE_TEXTO =
  /^(nome|(textos|legenda)\.[^.]+|zonas\.[^.]+\.[^.]+|(lugares|pecas)\.[^.]+\.nome|pecas\.[^.]+\.artigo|relacoes\.\d+\.perto)$/;

/** Devolve uma cópia de `cenario` com os `textos` no lugar dos originais. */
export function aplicarTextos(cenario: unknown, textos: unknown): unknown {
  const novos = new Map<string, unknown>();
  percorrer(textos, "", (valor, caminho) => novos.set(caminho, valor));

  const traduzido = percorrer(cenario, "", (valor, caminho) => {
    if (!CAMINHO_DE_TEXTO.test(caminho)) {
      return valor;
    }
    const novo = novos.get(caminho);
    if (typeof novo !== "string") {
      throw new ErroCenario(`textos do cenário: falta ${caminho}`);
    }
    novos.delete(caminho);
    return novo;
  });

  const [sobra] = novos.keys();
  if (sobra !== undefined) {
    throw new ErroCenario(`textos do cenário: sobra ${sobra}`);
  }
  return traduzido;
}

/** Copia o JSON trocando cada valor simples por `trocar(valor, caminho)`. */
function percorrer(valor: unknown, caminho: string, trocar: (valor: unknown, caminho: string) => unknown): unknown {
  const filho = (item: unknown, chave: string | number) =>
    percorrer(item, caminho === "" ? String(chave) : `${caminho}.${String(chave)}`, trocar);
  if (Array.isArray(valor)) {
    return valor.map(filho);
  }
  if (typeof valor === "object" && valor !== null) {
    return Object.fromEntries(Object.entries(valor).map(([chave, item]) => [chave, filho(item, chave)]));
  }
  return trocar(valor, caminho);
}
