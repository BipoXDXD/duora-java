import { expect, it } from "vitest";
import { importarEmIngles, portuguesEm, textosDe } from "./emIngles";

it.each(["Entrar na fila", "Você saiu", "Sair", "Meu perfil", "Tente de novo"])("acha o português em %j", (texto) => {
  expect(portuguesEm(texto)).not.toEqual([]);
});

it.each(["Join the queue", "You left Duora", "Do a face check", "Within 5 km (3 mi)", "Café Duora", "a, e, o"])(
  "não acusa %j",
  (texto) => {
    expect(portuguesEm(texto, ["Café"])).toEqual([]);
  },
);

it("importa o módulo com a página em inglês e depois volta ao português", async () => {
  const { idiomaDaPagina } = await importarEmIngles(() => import("../idioma/idioma"));
  expect(idiomaDaPagina).toBe("en");
});

it("sem o cookie, a página seguinte é em português", async () => {
  expect(document.cookie).not.toContain("idioma");
  const { idiomaDaPagina } = await import("../idioma/idioma");
  expect(idiomaDaPagina).toBe("pt");
});

it("percorre o catálogo inteiro e chama as funções", () => {
  const catalogo = { a: "um", b: { c: (n: number) => `dois ${String(n)}`, d: ["três"] } };
  expect(textosDe(catalogo)).toEqual(["um", "dois 2", "três"]);
});
