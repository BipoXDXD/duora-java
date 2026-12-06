import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { montarCasca } from "../rotas/montar";
import { stubarFetch } from "../teste/fetchFalso";
import { PedirRevisaoTela } from "./PedirRevisaoTela";

afterEach(() => {
  vi.unstubAllGlobals();
  history.pushState(null, "", "/");
});

describe("PedirRevisaoTela", () => {
  it("semTokenAvisaQueLinkEstaIncompletoOuInvalido", () => {
    render(<PedirRevisaoTela token={null} />);

    expect(screen.getByRole("heading", { level: 1, name: "Pedir revisão" })).toBeInTheDocument();
    expect(screen.getByText(/Este link está incompleto ou é inválido/)).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Voltar ao terraço" })).toHaveAttribute("href", "/");
  });

  it("validaTextoVazioEAcimaDeMilCaracteres", async () => {
    const usuario = userEvent.setup();
    render(<PedirRevisaoTela token="tok-123" />);

    const campo = screen.getByRole("textbox", { name: "Seu pedido de revisão" });
    expect(screen.getByText("0 / 1000")).toBeInTheDocument();

    await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Escreva o motivo do seu pedido de revisão.");
    expect(campo).toHaveAttribute("aria-invalid", "true");
    expect(campo).toHaveFocus();

    // 1001 emojis (cada um tem 2 unidades UTF-16, mas 1 code point).
    await usuario.click(campo);
    await usuario.paste("😀".repeat(1001));
    expect(screen.getByText("1001 / 1000")).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));
    expect(screen.getByRole("alert")).toHaveTextContent("O texto pode ter até 1000 caracteres.");
    expect(campo).toHaveFocus();
  });

  it("enviaRecurso202MostraMensagemComFoco", async () => {
    const usuario = userEvent.setup();
    const fetchFalso = stubarFetch(() =>
      Promise.resolve(
        new Response(
          JSON.stringify({
            mensagem: "Recebemos seu pedido. A revisão leva até 48 horas e a resposta chega por e-mail.",
          }),
          { status: 202, headers: { "Content-Type": "application/json" } },
        ),
      ),
    );
    render(<PedirRevisaoTela token="tok-abc" />);

    await usuario.type(screen.getByRole("textbox", { name: "Seu pedido de revisão" }), "  Acho que foi um engano.  ");
    await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));

    const confirmacao = await screen.findByRole("status");
    expect(confirmacao).toHaveTextContent(
      "Recebemos seu pedido. A revisão leva até 48 horas e a resposta chega por e-mail.",
    );
    expect(confirmacao).toHaveFocus();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Voltar ao terraço" })).toHaveAttribute("href", "/");

    const [, opcoes] = fetchFalso.mock.calls[0] ?? [];
    expect(fetchFalso.mock.calls[0]?.[0]).toBe("/api/recursos");
    expect(opcoes?.body).toBe(JSON.stringify({ token: "tok-abc", texto: "Acho que foi um engano." }));
  });

  it("trata422RecursoIndisponivelComoFinal", async () => {
    const usuario = userEvent.setup();
    stubarFetch(() =>
      Promise.resolve(
        new Response(
          JSON.stringify({
            codigo: "RECURSO_INDISPONIVEL",
            mensagem: "Este link de revisão não é válido ou já expirou.",
          }),
          { status: 422, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );
    render(<PedirRevisaoTela token="tok-expirado" />);

    await usuario.type(screen.getByRole("textbox", { name: "Seu pedido de revisão" }), "Meu pedido");
    await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));

    const alerta = await screen.findByRole("alert");
    expect(alerta).toHaveTextContent("Este link de revisão não é válido ou já expirou.");
    expect(alerta).toHaveFocus();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Voltar ao terraço" })).toHaveAttribute("href", "/");
  });

  it("trata429LimiteDeTaxaPermiteNovaTentativa", async () => {
    const usuario = userEvent.setup();
    stubarFetch(() =>
      Promise.resolve(
        new Response(JSON.stringify({ codigo: "LIMITE_DE_TAXA" }), {
          status: 429,
          headers: { "Content-Type": "application/problem+json", "Retry-After": "120" },
        }),
      ),
    );
    render(<PedirRevisaoTela token="tok-rate" />);

    await usuario.type(screen.getByRole("textbox", { name: "Seu pedido de revisão" }), "Meu pedido");
    await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));

    expect(await screen.findByText("Muitas tentativas. Tente de novo em 2 minutos.")).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Seu pedido de revisão" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Enviar pedido" })).not.toHaveAttribute("aria-disabled");
  });

  it("trataErroDeRedePermiteNovaTentativa", async () => {
    const usuario = userEvent.setup();
    stubarFetch(() => Promise.reject(new TypeError("Failed to fetch")));
    render(<PedirRevisaoTela token="tok-rede" />);

    await usuario.type(screen.getByRole("textbox", { name: "Seu pedido de revisão" }), "Meu pedido");
    await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));

    expect(
      await screen.findByText("Não conseguimos enviar seu pedido agora. Tente de novo em instantes."),
    ).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Seu pedido de revisão" })).toBeInTheDocument();
  });

  it("rotaRecursoExtraiELimpaHashAntesDoRender", async () => {
    const usuario = userEvent.setup();
    const corpos: unknown[] = [];
    stubarFetch((entrada, opcoes) => {
      if (entrada === "/api/recursos") {
        corpos.push(typeof opcoes?.body === "string" ? JSON.parse(opcoes.body) : null);
        return Promise.resolve(
          new Response(JSON.stringify({ mensagem: "Pedido recebido." }), {
            status: 202,
            headers: { "Content-Type": "application/json" },
          }),
        );
      }
      return Promise.resolve(new Response(null, { status: 503 }));
    });
    const raiz = document.createElement("div");
    document.body.append(raiz);
    history.pushState(null, "", "/recurso#t=token-da-url");

    let root: ReturnType<typeof montarCasca> | undefined;
    try {
      await act(async () => {
        root = montarCasca(raiz, location, history);
        await Promise.resolve();
      });

      expect(location.hash).toBe("");
      const campo = await screen.findByRole("textbox", { name: "Seu pedido de revisão" });
      await usuario.type(campo, "Por favor revejam.");
      await usuario.click(screen.getByRole("button", { name: "Enviar pedido" }));

      await waitFor(() => {
        expect(corpos).toEqual([{ token: "token-da-url", texto: "Por favor revejam." }]);
      });
    } finally {
      act(() => {
        root?.unmount();
      });
      raiz.remove();
    }
  });
});
