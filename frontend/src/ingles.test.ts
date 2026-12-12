import { afterEach, describe, expect, it, vi } from "vitest";
import indexHtml from "../index.html?raw";
import { importarEmIngles, portuguesEm } from "./teste/emIngles";
import { textosVisiveis } from "./teste/textosVisiveis";

/** Põe o index.html na página, como o navegador antes do JS. */
function abrirIndex() {
  const estatico = new DOMParser().parseFromString(indexHtml, "text/html");
  document.title = estatico.title;
  document.documentElement.lang = estatico.documentElement.lang;
  document.body.innerHTML = estatico.body.innerHTML;
}

afterEach(() => {
  document.body.replaceChildren();
  document.title = "";
  document.documentElement.lang = "";
  history.pushState(null, "", "/");
  vi.restoreAllMocks();
});

describe("primeira pintura em inglês", () => {
  it("o esqueleto, o título da aba e o idioma da página", async () => {
    const { escreverEsqueleto } = await importarEmIngles(() => import("./esqueleto"));
    abrirIndex();

    escreverEsqueleto(document);

    expect(document.documentElement.lang).toBe("en-US");
    expect(document.title).toBe("Before the first star");
    expect(document.querySelector("h1")?.textContent).toBe("Before the first star");
    expect(portuguesEm(textosVisiveis().join("\n"))).toEqual([]);
  });

  it("em português, fica como o index.html", async () => {
    const { escreverEsqueleto } = await import("./esqueleto");
    abrirIndex();

    escreverEsqueleto(document);

    expect(document.documentElement.lang).toBe("pt-BR");
    expect(document.title).toBe("Antes da primeira estrela");
    expect(document.querySelector("h1")?.textContent).toBe("Antes da primeira estrela");
  });

  it("o aviso da casca que não carregou", async () => {
    const { despachar } = await importarEmIngles(() => import("./despachar"));
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    const raiz = document.createElement("div");
    document.body.append(raiz);

    history.pushState(null, "", "/conta");

    despachar(location, history, raiz, {
      iniciarEncontro: vi.fn(),
      iniciarTerraco: vi.fn(),
      carregarCasca: () => Promise.reject(new TypeError("chunk")),
    });

    await vi.waitFor(() => {
      expect(raiz.querySelector('[role="alert"]')?.textContent).toBe(
        "This page didn't load. Check your connection and reload.",
      );
    });
  });
});
