import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ComponentType } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it } from "vitest";
import type { DadosDeNamoro, DadosDeOrientacao, MeuPerfil, PreferenciasDeEncontro } from "../../api/perfil";
import { importarEmIngles, portuguesEm, textosDe } from "../../teste/emIngles";
import { portuguesNaTela, textosIguais } from "../../teste/telaEmIngles";
import * as textosEmPortugues from "./textos";

const APELIDO = "Não Sei";
const BIO = "Gosto de pão de queijo e de conversar à noite.";
const DADOS_DA_PESSOA = [APELIDO, BIO];

const PERFIL: MeuPerfil = {
  versao: 3,
  apelido: APELIDO,
  pronomes: "ELU_DELU",
  descricaoPronomes: null,
  intencoes: ["AMIZADE", "NAMORO"],
  bio: BIO,
  pausada: false,
  prontoParaFila: true,
  pendencias: [],
  foto: { aprovada: null, pendente: null, recusadaEm: null },
};
const URLS = { nitida: "/api/fotos/f/nitida", borrada: "/api/fotos/f/borrada" };
const PREFERENCIAS: PreferenciasDeEncontro = {
  versao: 2,
  idadeMinima: 25,
  idadeMaxima: 40,
  raio: "ATE_20_KM",
  raioObrigatorio: true,
};
const NAMORO: DadosDeNamoro = {
  genero: "OUTRO",
  descricaoGenero: null,
  interesses: ["MULHER"],
  consentidoEm: "2026-11-28T12:00:00Z",
};
const ORIENTACAO: DadosDeOrientacao = {
  orientacao: "OUTRA",
  descricaoOrientacao: null,
  mostrarOrientacao: false,
  consentidaEm: "2026-11-28T12:00:00Z",
};

function abrir(Tela: ComponentType, dados: readonly (readonly [string[], unknown])[]) {
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  cliente.setQueryData(["conta"], { estado: "ATIVA", cadastroConcluido: true, verificada: true });
  for (const [chave, valor] of dados) {
    cliente.setQueryData(chave, valor);
  }
  const roteador = createMemoryRouter([{ path: "/", Component: Tela }]);
  render(
    <QueryClientProvider client={cliente}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
  return userEvent.setup();
}

afterEach(() => {
  Reflect.deleteProperty(window.navigator, "geolocation");
});

describe("perfil em inglês", () => {
  it("catalogoTraduzido", async () => {
    const textos = await importarEmIngles(() => import("./textos"));

    expect(textosDe(textos).flatMap((texto) => portuguesEm(texto))).toEqual([]);
    expect(textosIguais(textosEmPortugues, textos)).toEqual(["Gay", "Pansexual", "Queer", "2 · Duora"]);
  });

  it("rotulosCitadosPelosErrosDoServidor", async () => {
    const textos = await importarEmIngles(() => import("./textos"));

    expect(textos.NAVEGACAO_DO_PERFIL.meuPerfil).toBe("My profile");
    expect(textos.MEU_PERFIL.titulo).toBe("My profile");
    expect(textos.MEU_PERFIL.rotuloDasIntencoes).toBe("How you want to use Duora");
    expect(textos.ROTULO_DAS_INTENCOES.NAMORO).toBe("Dating");
    expect(textos.PAUSA.voltar).toBe("Make yourself visible again");
    expect([
      textos.ROTULO_DOS_PRONOMES.OUTROS,
      textos.ROTULO_DO_GENERO.OUTRO,
      textos.ROTULO_DA_ORIENTACAO.OUTRA,
    ]).toEqual(["Prefer to describe", "Prefer to describe", "Prefer to describe"]);
  });

  it("distanciasComMilhas", async () => {
    const { LOCALIZACAO, ROTULO_DOS_RAIOS } = await importarEmIngles(() => import("./textos"));

    expect(ROTULO_DOS_RAIOS).toEqual({
      ATE_5_KM: "Within 5 km (3 mi)",
      ATE_20_KM: "Within 20 km (12 mi)",
      ATE_50_KM: "Within 50 km (31 mi)",
      SEM_LIMITE: "No limit",
    });
    expect(LOCALIZACAO.explicacao).toContain("about 5 km (3 mi) wide");
  });

  it("meuPerfil", async () => {
    const { MeuPerfil: Tela } = await importarEmIngles(() => import("./MeuPerfil"));
    const usuario = abrir(Tela, [
      [["perfil"], PERFIL],
      [["perfil", "namoro"], NAMORO],
    ]);

    expect(document.title).toBe("My profile · Duora");
    expect(screen.getAllByText("they/them")).toHaveLength(2);
    expect(screen.getByRole("textbox", { name: "About you" })).toHaveValue(BIO);
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);

    await usuario.click(screen.getByRole("checkbox", { name: "Dating" }));
    await usuario.click(screen.getByRole("radio", { name: "Prefer to describe" }));
    expect(screen.getByText(/If you save without Dating/)).toBeInTheDocument();
    await usuario.clear(screen.getByRole("textbox", { name: "Nickname" }));
    await usuario.click(screen.getByRole("button", { name: "Save profile" }));
    expect(screen.getByText("Enter a nickname.")).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("perfilNovoPausadoEFoto", async () => {
    const { MeuPerfil: Tela } = await importarEmIngles(() => import("./MeuPerfil"));
    for (const perfil of [
      { ...PERFIL, versao: null, apelido: null, bio: "" },
      { ...PERFIL, pausada: true, foto: { aprovada: URLS, pendente: URLS, recusadaEm: null } },
      { ...PERFIL, foto: { aprovada: null, pendente: null, recusadaEm: "2026-11-28T12:00:00Z" } },
    ]) {
      abrir(Tela, [
        [["perfil"], perfil],
        [["perfil", "namoro"], null],
      ]);
    }

    expect(screen.getByRole("button", { name: "Make yourself visible again" })).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("preferenciasELocalizacao", async () => {
    Object.defineProperty(window.navigator, "geolocation", {
      configurable: true,
      value: {
        getCurrentPosition: (_: PositionCallback, falha: PositionErrorCallback) => {
          falha({ code: 1, message: "", PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 });
        },
      },
    });
    const { Preferencias } = await importarEmIngles(() => import("./Preferencias"));
    const usuario = abrir(Preferencias, [
      [["perfil", "preferencias"], PREFERENCIAS],
      [["perfil", "localizacao"], { consentida: false, atualizadaEm: null }],
    ]);

    expect(screen.getByRole("radio", { name: "Within 20 km (12 mi)" })).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Use my location" }));
    expect(await screen.findByText(/allow location access in your browser settings/)).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
  });

  it("namoroComADataNoFormatoAmericano", async () => {
    const { Namoro } = await importarEmIngles(() => import("./Namoro"));
    const usuario = abrir(Namoro, [
      [["perfil"], PERFIL],
      [["perfil", "namoro"], NAMORO],
    ]);

    expect(screen.getByText("You agreed on November 28, 2026.")).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Delete dating information" }));
    await usuario.click(screen.getByRole("button", { name: "Save dating information" }));
    expect(portuguesNaTela()).toEqual([]);
  });

  it("namoroDesligado", async () => {
    const { Namoro } = await importarEmIngles(() => import("./Namoro"));
    abrir(Namoro, [
      [["perfil"], { ...PERFIL, intencoes: ["AMIZADE"] }],
      [["perfil", "namoro"], null],
    ]);

    expect(screen.getByRole("link", { name: "Go to My profile" })).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
  });

  it("orientacaoComADataNoFormatoAmericano", async () => {
    const { Orientacao } = await importarEmIngles(() => import("./Orientacao"));
    const usuario = abrir(Orientacao, [[["perfil", "orientacao"], ORIENTACAO]]);

    expect(screen.getByText("You agreed on November 28, 2026.")).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "Straight" })).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Save orientation" }));
    expect(portuguesNaTela()).toEqual([]);
  });

  it("perfilDeOutraPessoaENavegacao", async () => {
    const { PerfilDeOutraPessoa } = await importarEmIngles(() => import("./PerfilDeOutraPessoa"));
    const { LayoutDoPerfil } = await import("./LayoutDoPerfil");
    for (const perfil of [{ apelido: APELIDO, foto: null, pronomes: null, verificado: true }, null]) {
      const roteador = createMemoryRouter([
        {
          path: "/",
          Component: LayoutDoPerfil,
          children: [{ index: true, loader: () => perfil, Component: PerfilDeOutraPessoa }],
        },
      ]);
      await act(async () => {
        render(<RouterProvider router={roteador} />);
        await Promise.resolve();
      });
    }

    expect(await screen.findByRole("heading", { level: 1, name: "Profile unavailable" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { level: 1, name: APELIDO })).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });
});
