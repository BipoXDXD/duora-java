import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useRef } from "react";
import { createMemoryRouter, Link, Outlet, RouterProvider, useNavigate } from "react-router";
import { describe, expect, it } from "vitest";
import { useFocoNaChegada } from "./useFocoNaChegada";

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

function renderizar(inicio: string) {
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

  it("focoQueSegueNumControleFica", async () => {
    renderizar("/origem");
    const botao = screen.getByRole("button", { name: "Navegar daqui" });

    await userEvent.click(botao);

    await screen.findByRole("heading", { name: "Destino" });
    expect(botao).toHaveFocus();
  });
});
