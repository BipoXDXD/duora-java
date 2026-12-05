import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useRef } from "react";
import { createMemoryRouter, Link, Outlet, RouterProvider, useNavigate, type InitialEntry } from "react-router";
import { afterEach, describe, expect, it } from "vitest";
import { acompanharNavegacao, marcarNavegacaoEntreDocumentos } from "./navegacaoNoDocumento";
import { useFocoNaChegada } from "./useFocoNaChegada";

afterEach(() => {
  sessionStorage.clear();
});

function Destino() {
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);
  return (
    <h1 ref={titulo} tabIndex={-1}>
      Destino
    </h1>
  );
}

function Origem() {
  return <Link to="/destino">Ir ao destino</Link>;
}

/** Um controle fora da tela trocada: continua no lugar depois da navegação. */
function Moldura() {
  const navegar = useNavigate();
  return (
    <>
      <button
        type="button"
        onClick={() => {
          void navegar("/destino");
        }}
      >
        Navegar daqui
      </button>
      <Outlet />
    </>
  );
}

function renderizar(inicio: InitialEntry) {
  const roteador = createMemoryRouter(
    [
      {
        Component: Moldura,
        children: [
          { path: "/origem", Component: Origem },
          { path: "/destino", Component: Destino },
        ],
      },
    ],
    { initialEntries: [inicio] },
  );
  acompanharNavegacao(roteador);
  render(<RouterProvider router={roteador} />);
}

describe("useFocoNaChegada", () => {
  it("chegadaPorLinkLevaOFocoAoTitulo", async () => {
    renderizar("/origem");

    await userEvent.click(screen.getByRole("link", { name: "Ir ao destino" }));

    expect(await screen.findByRole("heading", { name: "Destino" })).toHaveFocus();
  });

  it("primeiraCargaNaoMexeNoFoco", async () => {
    renderizar("/destino");

    expect(await screen.findByRole("heading", { name: "Destino" })).not.toHaveFocus();
  });

  it("recargaDepoisDeNavegarNaoMexeNoFoco", async () => {
    // Depois de uma navegação interna, a key fica no history.state e volta no F5.
    renderizar({ pathname: "/destino", key: "chave-que-sobreviveu-ao-f5" });

    expect(await screen.findByRole("heading", { name: "Destino" })).not.toHaveFocus();
  });

  it("focoQueSegueNumControleFica", async () => {
    renderizar("/origem");
    const botao = screen.getByRole("button", { name: "Navegar daqui" });

    await userEvent.click(botao);

    await screen.findByRole("heading", { name: "Destino" });
    expect(botao).toHaveFocus();
  });

  it("chegadaPorRecargaDeDocumentoLevaOFocoAoTituloESomeNaRecargaSeguinte", async () => {
    marcarNavegacaoEntreDocumentos("/destino");

    renderizar("/destino");

    expect(await screen.findByRole("heading", { name: "Destino" })).toHaveFocus();

    cleanup();
    renderizar("/destino");

    expect(await screen.findByRole("heading", { name: "Destino" })).not.toHaveFocus();
  });

  it("chegadaPorRecargaEmOutroCaminhoNaoMexeNoFoco", async () => {
    marcarNavegacaoEntreDocumentos("/outro");

    renderizar("/destino");

    expect(await screen.findByRole("heading", { name: "Destino" })).not.toHaveFocus();
  });
});
