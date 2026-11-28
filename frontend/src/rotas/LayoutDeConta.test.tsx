import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Conta } from "../api/estadoDaConta";
import { renovarAvisos } from "../notificacao/avisos";
import { LayoutDeConta } from "./LayoutDeConta";

vi.mock("../notificacao/avisos", () => ({ renovarAvisos: vi.fn() }));

const ATIVA: Conta = { estado: "ATIVA", cadastroConcluido: true, verificada: false };
const AGUARDANDO: Conta = { estado: "AGUARDANDO_VERIFICACAO", cadastroConcluido: false, verificada: false };

beforeEach(() => {
  vi.mocked(renovarAvisos).mockResolvedValue(undefined);
  // O rodapé lê o contato das versões legais; aqui ela nunca responde.
  vi.stubGlobal(
    "fetch",
    vi.fn(() => new Promise<Response>(() => undefined)),
  );
});

afterEach(() => {
  vi.mocked(renovarAvisos).mockReset();
  vi.unstubAllGlobals();
});

function renderizar(conta: Conta | null) {
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  if (conta !== null) {
    cliente.setQueryData(["conta"], conta);
  }
  const roteador = createMemoryRouter(
    [
      {
        path: "/",
        Component: LayoutDeConta,
        children: [
          { path: "conta", element: <h1>Minha conta</h1> },
          { path: "perfil", element: <h1>Meu perfil</h1> },
        ],
      },
    ],
    { initialEntries: ["/conta"] },
  );
  render(
    <QueryClientProvider client={cliente}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
  return { cliente, roteador };
}

describe("LayoutDeConta", () => {
  it("contaAtivaRenovaOsAvisosUmaVezPorCarga", async () => {
    const { roteador } = renderizar(ATIVA);
    await screen.findByRole("heading", { name: "Minha conta" });

    await act(() => roteador.navigate("/perfil"));
    await screen.findByRole("heading", { name: "Meu perfil" });

    expect(renovarAvisos).toHaveBeenCalledOnce();
    expect(renovarAvisos).toHaveBeenCalledWith(ATIVA);
  });

  it("contaQueNaoEstaAtivaNaoRenova", async () => {
    renderizar(AGUARDANDO);
    await screen.findByRole("heading", { name: "Minha conta" });

    expect(renovarAvisos).not.toHaveBeenCalled();
  });

  it("contaQueFicaAtivaDepoisRenova", async () => {
    const { cliente } = renderizar(null);
    await screen.findByRole("heading", { name: "Minha conta" });
    expect(renovarAvisos).not.toHaveBeenCalled();

    act(() => {
      cliente.setQueryData(["conta"], ATIVA);
    });

    await vi.waitFor(() => {
      expect(renovarAvisos).toHaveBeenCalledOnce();
    });
  });
});
