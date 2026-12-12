import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Conta } from "../../api/estadoDaConta";
import { importarEmIngles, portuguesEm, textosDe } from "../../teste/emIngles";
import { VERSOES_LEGAIS } from "../../teste/fetchFalso";
import { textosVisiveis } from "../../teste/textosVisiveis";
import { turnstileFalso } from "../../teste/turnstileFalso";

vi.mock("../../notificacao/avisos", () => ({
  ativarAvisos: vi.fn(),
  situacaoDosAvisos: () => Promise.resolve("ativos"),
  desativarAvisos: () => Promise.resolve(),
}));

/** O botão de ativar os avisos tem os textos e os testes dele em telas/encontrar. */
vi.mock("../encontrar/AtivarAvisos", () => ({ AtivarAvisos: () => null }));

type Respostas = Record<string, { status: number; corpo?: unknown } | "rede">;

/** Responde cada caminho com a resposta dele; "rede" cai, e caminho fora da lista nunca responde. */
function responder(respostas: Respostas) {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>((entrada) => {
      const resposta = typeof entrada === "string" ? respostas[entrada] : undefined;
      if (resposta === undefined) {
        return new Promise<Response>(() => undefined);
      }
      if (resposta === "rede") {
        return Promise.reject(new TypeError("Failed to fetch"));
      }
      const corpo = resposta.corpo === undefined ? null : JSON.stringify(resposta.corpo);
      return Promise.resolve(
        new Response(corpo, { status: resposta.status, headers: { "Content-Type": "application/json" } }),
      );
    }),
  );
}

function montar(tela: ReactElement, caminho = "/", conta: Conta | null = null) {
  const roteador = createMemoryRouter([{ path: caminho, loader: () => conta, element: tela }], {
    initialEntries: [caminho],
  });
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
}

function esperarSoIngles() {
  expect(portuguesEm(textosVisiveis().join("\n"))).toEqual([]);
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("telas de conta em inglês", () => {
  it("todo texto do catálogo", async () => {
    const catalogo = await importarEmIngles(() => import("./textos"));

    expect(portuguesEm(textosDe(catalogo).join("\n"))).toEqual([]);
  });

  it.each([
    [1, "Too many attempts. Try again in 1 minute."],
    [60, "Too many attempts. Try again in 1 minute."],
    [61, "Too many attempts. Try again in 2 minutes."],
  ])("a espera de %d segundos", async (segundos, texto) => {
    const { textoDeEspera } = await importarEmIngles(() => import("./textos"));

    expect(textoDeEspera(segundos)).toBe(texto);
  });

  it("entrar, com a falha no envio", async () => {
    const { Entrar } = await importarEmIngles(() => import("./Entrar"));
    responder({
      "/api/conta/configuracao": { status: 200, corpo: { chaveDoSiteTurnstile: "chave" } },
      "/api/conta/entrar": "rede",
    });
    const widget = turnstileFalso();
    montar(<Entrar carregarTurnstile={widget.carregar} />);
    await vi.waitFor(() => {
      expect(widget.desenhar).toHaveBeenCalled();
    });
    esperarSoIngles();

    widget.resolverDesafio("token");
    await userEvent.type(screen.getByLabelText("Your email"), "ana@exemplo.com");
    await userEvent.click(screen.getByRole("button", { name: "Send link" }));

    expect(
      // A tela repete o envio depois de 1 s, e só então avisa.
      await screen.findByText(
        "We couldn't confirm that the link was sent. Try again in a moment.",
        {},
        { timeout: 3_000 },
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: "Sign in to Duora" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("entrar sem a verificação de segurança", async () => {
    const { Entrar } = await importarEmIngles(() => import("./Entrar"));
    responder({ "/api/conta/configuracao": { status: 503 } });

    montar(<Entrar carregarTurnstile={turnstileFalso().carregar} />);

    expect(await screen.findByText("We couldn't load the security check.")).toBeInTheDocument();
    esperarSoIngles();
  });

  it("confirmar a entrada, com a falha", async () => {
    const { ConfirmarEntrada } = await importarEmIngles(() => import("./ConfirmarEntrada"));
    responder({ "/api/conta/confirmar": "rede" });
    montar(<ConfirmarEntrada token="abc" navegarParaPagina={vi.fn()} />);
    expect(await screen.findByRole("heading", { level: 1, name: "Confirm sign-in" })).toBeInTheDocument();
    esperarSoIngles();

    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));

    expect(await screen.findByText("We couldn't confirm your sign-in. Try again in a moment.")).toBeInTheDocument();
    esperarSoIngles();
  });

  it("confirmar sem o código do link", async () => {
    const { ConfirmarEntrada } = await importarEmIngles(() => import("./ConfirmarEntrada"));

    montar(<ConfirmarEntrada token={null} navegarParaPagina={vi.fn()} />);

    expect(await screen.findByRole("link", { name: "Request a new link" })).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o cadastro, dos documentos à falha", async () => {
    const { Cadastro } = await importarEmIngles(() => import("./Cadastro"));
    responder({
      "/api/legal/versoes": { status: 200, corpo: VERSOES_LEGAIS },
      "/api/conta/cadastro": "rede",
    });
    montar(<Cadastro navegarParaPagina={vi.fn()} />);
    const data = await screen.findByLabelText("Date of birth");
    expect(screen.getByText(/^Read the/)).toHaveTextContent(
      "Read the Terms of Use (opens in a new tab) and the Privacy Policy (opens in a new tab).",
    );
    const concluir = screen.getByRole("button", { name: "Finish signing up" });

    await userEvent.click(concluir);
    expect(screen.getByRole("alert")).toHaveTextContent("Enter your date of birth.");
    esperarSoIngles();

    fireEvent.change(data, { target: { value: "2000-01-31" } });
    await userEvent.click(concluir);
    expect(screen.getByRole("alert")).toHaveTextContent("Check the box to accept the terms.");

    await userEvent.click(
      screen.getByRole("checkbox", { name: "I've read and accept the Terms of Use and Privacy Policy" }),
    );
    await userEvent.click(concluir);
    expect(await screen.findByText("We couldn't finish your sign-up. Try again in a moment.")).toBeInTheDocument();
    esperarSoIngles();
  });

  it("o cadastro sem os termos", async () => {
    const { Cadastro } = await importarEmIngles(() => import("./Cadastro"));
    responder({ "/api/legal/versoes": "rede" });

    montar(<Cadastro navegarParaPagina={vi.fn()} />);

    expect(await screen.findByText("We couldn't load the terms. Try again in a moment.")).toBeInTheDocument();
    esperarSoIngles();
  });

  it.each<[situacao: string, conta: Conta]>([
    ["ativa e verificada", { estado: "ATIVA", cadastroConcluido: true, verificada: true }],
    ["sem a idade confirmada", { estado: "AGUARDANDO_VERIFICACAO", cadastroConcluido: false, verificada: false }],
  ])("minha conta %s", async (_situacao, conta) => {
    const { MinhaConta } = await importarEmIngles(() => import("./MinhaConta"));
    responder({});

    montar(<MinhaConta />, "/conta", conta);

    expect(await screen.findByRole("heading", { level: 1, name: "My account" })).toBeInTheDocument();
    if (conta.estado === "ATIVA") {
      expect(await screen.findByRole("button", { name: "Turn off notifications" })).toBeInTheDocument();
      expect(screen.getByRole("link", { name: "My profile" })).toBeInTheDocument();
    } else {
      expect(screen.getByRole("link", { name: "Confirm my age" })).toBeInTheDocument();
    }
    esperarSoIngles();
  });

  it("sair e excluir, da falha à conta excluída", async () => {
    const { MinhaConta } = await importarEmIngles(() => import("./MinhaConta"));
    responder({ "/api/conta/sair": "rede", "/api/conta/exclusao": { status: 204 } });
    montar(<MinhaConta />, "/conta", { estado: "ATIVA", cadastroConcluido: true, verificada: false });

    await userEvent.click(await screen.findByRole("button", { name: "Sign out" }));
    expect(await screen.findByText("We couldn't sign you out. Try again in a moment.")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Delete account" }));
    const dialogo = screen.getByRole("dialog", { name: "Delete your account?" });
    expect(within(dialogo).getByRole("button", { name: "Cancel" })).toBeInTheDocument();
    esperarSoIngles();

    await userEvent.click(within(dialogo).getByRole("button", { name: "Delete account" }));
    expect(await screen.findByRole("heading", { level: 1, name: "Account deleted" })).toBeInTheDocument();
    expect(document.title).toBe("Account deleted · Duora");
    esperarSoIngles();
  });
});
