import { afterEach, describe, expect, it, vi } from "vitest";
import { importarEmIngles } from "../teste/emIngles";

afterEach(() => {
  vi.doUnmock("./inicial.en");
  vi.restoreAllMocks();
});

const importar = () => import("../componentes/textos");

describe("catálogo inicial", () => {
  it("em português não busca o inglês", async () => {
    const buscou = vi.fn();
    vi.resetModules();
    vi.doMock("./inicial.en", () => {
      buscou();
      return {};
    });
    const { RODAPE } = await importar();
    const { aplicarIdioma } = await import("./inicial");
    await aplicarIdioma();
    expect(RODAPE.termos).toBe("Termos de uso");
    expect(buscou).not.toHaveBeenCalled();
  });

  it("em inglês troca os textos de quem já importou o catálogo", async () => {
    const { RODAPE } = await importarEmIngles(importar);
    expect(RODAPE.termos).toBe("Terms of Use");
  });

  it("sem o arquivo do inglês a página abre em português", async () => {
    const aviso = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    vi.doMock("./inicial.en", () => {
      throw new Error("sem rede");
    });
    const { RODAPE } = await importarEmIngles(importar);
    expect(RODAPE.termos).toBe("Termos de uso");
    expect(aviso).toHaveBeenCalledOnce();
  });
});
