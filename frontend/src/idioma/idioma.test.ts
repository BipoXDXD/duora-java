import { describe, expect, it } from "vitest";
import { emIdioma, escolherTextos, idiomaDaPagina, lerIdioma, localeDe } from "./idioma";

describe("lerIdioma", () => {
  it.each([
    ["idioma=en", "en"],
    ["idioma=pt", "pt"],
    ["outro=1; idioma=en; mais=2", "en"],
    ["idioma=en; idioma=pt", "en"],
    ["", "pt"],
    ["idioma=", "pt"],
    ["idioma=fr", "pt"],
    ["idioma=EN", "pt"],
    ["meuidioma=en", "pt"],
    ["idioma", "pt"],
  ])("lê %j como %s", (cookie, esperado) => {
    expect(lerIdioma(cookie)).toBe(esperado);
  });
});

describe("textos por idioma", () => {
  const catalogos = {
    pt: { titulo: "Na fila", dias: (n: number) => `há ${String(n)} dias`, grupo: { sair: "Sair" } },
    en: { titulo: "In the queue", dias: (n: number) => `${String(n)} days ago`, grupo: { sair: "Leave" } },
  } as const;

  it("devolve os textos do idioma pedido", () => {
    const ingles = escolherTextos("en", catalogos);
    expect([ingles.titulo, ingles.dias(2), ingles.grupo.sair]).toEqual(["In the queue", "2 days ago", "Leave"]);
    expect(escolherTextos("pt", catalogos).titulo).toBe("Na fila");
  });

  it("sem cookie a página fica em português", () => {
    expect(idiomaDaPagina).toBe("pt");
    expect(emIdioma(catalogos).titulo).toBe("Na fila");
  });

  it("não compila com texto faltando ou sobrando em inglês", () => {
    // @ts-expect-error falta `sair` em inglês
    escolherTextos("en", { pt: { titulo: "a", sair: "b" }, en: { titulo: "c" } });
    // @ts-expect-error `extra` só existe em inglês
    escolherTextos("en", { pt: { titulo: "a" }, en: { titulo: "c", extra: "d" } });
    // @ts-expect-error `extra` só existe no grupo em inglês
    escolherTextos("en", { pt: { grupo: { sair: "a" } }, en: { grupo: { sair: "b", extra: "c" } } });
    // @ts-expect-error a função em inglês pede um argumento que a outra não recebe
    escolherTextos("en", { pt: { dias: () => "a" }, en: { dias: (n: number) => String(n) } });
    expect.assertions(0);
  });
});

it("cada idioma tem o seu locale", () => {
  expect([localeDe("pt"), localeDe("en")]).toEqual(["pt-BR", "en-US"]);
});
