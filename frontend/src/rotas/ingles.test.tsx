import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from "vitest";
import { importarEmIngles, portuguesEm } from "../teste/emIngles";
import { stubarFetch } from "../teste/fetchFalso";
import { textosVisiveis } from "../teste/textosVisiveis";

beforeEach(() => {
  stubarFetch();
});

afterEach(() => {
  vi.unstubAllGlobals();
});

function esperarSoIngles() {
  expect(portuguesEm(textosVisiveis().join("\n"))).toEqual([]);
}

/** Abre uma rota cujo loader falha com `erro`. */
function abrirComErro(erro: Error, ErrorBoundary: () => ReactElement) {
  const roteador = createMemoryRouter(
    [
      {
        path: "/",
        loader: () => {
          throw erro;
        },
        element: null,
        ErrorBoundary,
      },
    ],
    { initialEntries: ["/"] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
}

describe("casca de conta em inglês", () => {
  it("a página não encontrada, com a moldura", async () => {
    const { montarCasca } = await importarEmIngles(() => import("./montar"));
    const raiz = document.createElement("div");
    document.body.append(raiz);
    history.pushState(null, "", "/qualquer");
    const root = await act(() => Promise.resolve(montarCasca(raiz, location, history)));
    onTestFinished(() => {
      act(() => {
        root.unmount();
      });
      raiz.remove();
      history.pushState(null, "", "/");
    });

    expect(await screen.findByRole("heading", { level: 1, name: "Page not found" })).toBeInTheDocument();
    expect(document.title).toBe("Page not found · Duora");
    expect(await screen.findByRole("link", { name: "Contact" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("a falha de uma rota", async () => {
    const { ErroDaConta } = await importarEmIngles(() => import("./ErroDaConta"));

    abrirComErro(new TypeError("chunk"), ErroDaConta);

    expect(await screen.findByRole("heading", { level: 1, name: "We couldn't open this page" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Try again" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("a conta indisponível", async () => {
    const { ErroDaConta, ErroHttp } = await importarEmIngles(async () => ({
      ...(await import("./ErroDaConta")),
      ...(await import("../api/http")),
    }));

    abrirComErro(new ErroHttp({ status: 403, codigo: "CONTA_INDISPONIVEL" }), ErroDaConta);

    expect(await screen.findByRole("heading", { level: 1, name: "Account unavailable" })).toBeInTheDocument();
    expect(screen.getByText("This account isn't available.")).toBeInTheDocument();
    esperarSoIngles();
  });
});
