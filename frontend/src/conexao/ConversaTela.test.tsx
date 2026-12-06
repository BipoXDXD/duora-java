import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ambienteDaConexao,
  canalDaConexao,
  CONEXAO_ID,
  jsonDaConexao,
  mensagemDaConexao,
  urlDoPedido,
  PERFIL_DA_CONEXAO,
} from "../teste/conexao";
import { ConversaTela } from "./ConversaTela";

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function responderConversa(mensagens = [mensagemDaConexao(2), mensagemDaConexao(4), mensagemDaConexao(6, true)]) {
  return vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
    if (urlDoPedido(entrada).endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
    if (urlDoPedido(entrada).endsWith("/lidas") || opcoes?.method === "DELETE")
      return Promise.resolve(new Response(null, { status: 204 }));
    if (opcoes?.method === "POST") return Promise.resolve(jsonDaConexao(mensagemDaConexao(8, true), 201));
    return Promise.resolve(jsonDaConexao({ mensagens }));
  });
}

describe("ConversaTela", () => {
  it("tentarDeNovoReenviaMaiorMarcoPendenteSemNovaIntersecao", async () => {
    let callback: IntersectionObserverCallback | undefined;
    const observados = new Set<Element>();
    vi.stubGlobal(
      "IntersectionObserver",
      class {
        constructor(fn: IntersectionObserverCallback) {
          callback = fn;
        }
        observe(elemento: Element) {
          observados.add(elemento);
        }
        disconnect() {
          observados.clear();
        }
      },
    );
    const marcos: string[] = [];
    let confirmarLeitura: ((resposta: Response) => void) | undefined;
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
      if (url.endsWith("/lidas")) {
        marcos.push(typeof opcoes?.body === "string" ? opcoes.body : "");
        if (marcos.length === 1)
          return Promise.resolve(jsonDaConexao({ codigo: "SERVIDOR", mensagem: "Leitura não confirmada." }, 503));
        return new Promise<Response>((resolve) => {
          confirmarLeitura = resolve;
        });
      }
      return Promise.resolve(
        jsonDaConexao({ mensagens: url.includes("depois=") ? [] : [mensagemDaConexao(2), mensagemDaConexao(4)] }),
      );
    });
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await screen.findByText("mensagem 4");
    const alvo = [...observados].find((elemento) => elemento.getAttribute("data-seq") === "4");
    expect(alvo).toBeDefined();
    act(() => {
      callback?.(
        [{ target: alvo, isIntersecting: true, intersectionRatio: 1 } as IntersectionObserverEntry],
        {} as IntersectionObserver,
      );
    });
    expect(await screen.findByRole("alert")).toHaveTextContent("Leitura não confirmada.");

    await usuario.click(screen.getByRole("button", { name: "Tentar de novo" }));

    await waitFor(() => {
      expect(marcos).toEqual(['{"ate":4}', '{"ate":4}']);
    });
    expect(screen.getByRole("alert")).toHaveTextContent("Leitura não confirmada.");
    await act(() => Promise.resolve(confirmarLeitura?.(new Response(null, { status: 204 }))));
    await waitFor(() => {
      expect(screen.getByRole("alert")).toBeEmptyDOMElement();
    });
    expect(screen.queryByText(/visualizad[oa]/i)).not.toBeInTheDocument();
  });

  it("marcoSoDoMaiorItemVisivel", async () => {
    let callback: IntersectionObserverCallback | undefined;
    const observados = new Set<Element>();
    vi.stubGlobal(
      "IntersectionObserver",
      class {
        constructor(fn: IntersectionObserverCallback) {
          callback = fn;
        }
        observe(elemento: Element) {
          observados.add(elemento);
        }
        unobserve(elemento: Element) {
          observados.delete(elemento);
        }
        disconnect() {
          observados.clear();
        }
      },
    );
    const fetchFalso = responderConversa();
    const ambiente = ambienteDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambiente.wrapper,
    });
    await screen.findByText("mensagem 4");
    expect(fetchFalso.mock.calls.filter(([url]) => urlDoPedido(url).endsWith("/lidas"))).toHaveLength(0);
    const alvo = [...observados].find((elemento) => elemento.getAttribute("data-seq") === "2");
    expect(alvo).toBeDefined();
    // Uma mensagem alta pode ocupar mais de duas telas: a parte visível também é leitura real.
    act(() => {
      callback?.(
        [{ target: alvo, isIntersecting: true, intersectionRatio: 0.25 } as IntersectionObserverEntry],
        {} as IntersectionObserver,
      );
    });
    await waitFor(() => {
      expect(
        fetchFalso.mock.calls.filter(([url]) => urlDoPedido(url).endsWith("/lidas")).map(([, opcoes]) => opcoes?.body),
      ).toEqual(['{"ate":2}']);
    });
    expect([...observados].some((elemento) => elemento.getAttribute("data-seq") === "6")).toBe(false);
    const outro = [...observados].find((elemento) => elemento.getAttribute("data-seq") === "4");
    act(() => {
      callback?.(
        [
          { target: outro, isIntersecting: true, intersectionRatio: 1 } as IntersectionObserverEntry,
          { target: alvo, isIntersecting: true, intersectionRatio: 1 } as IntersectionObserverEntry,
        ],
        {} as IntersectionObserver,
      );
    });
    await waitFor(() => {
      expect(
        fetchFalso.mock.calls.filter(([url]) => urlDoPedido(url).endsWith("/lidas")).map(([, opcoes]) => opcoes?.body),
      ).toEqual(['{"ate":2}', '{"ate":4}']);
    });
    expect(screen.queryByText(/visualizad[oa]/i)).not.toBeInTheDocument();
  });

  it("aceita1000CodePointsSemCortarEmojisEValidaExcesso", async () => {
    const usuario = userEvent.setup();
    const fetchFalso = responderConversa([]);
    const ambiente = ambienteDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambiente.wrapper,
    });
    const campo = await screen.findByRole("textbox", { name: "Mensagem" });
    fireEvent.change(campo, { target: { value: "😀".repeat(1000) } });
    expect(screen.getByText("1000 / 1000")).toBeVisible();
    await usuario.click(screen.getByRole("button", { name: "Enviar" }));
    await waitFor(() => {
      expect(
        fetchFalso.mock.calls.some(([, opcoes]) => opcoes?.body === JSON.stringify({ texto: "😀".repeat(1000) })),
      ).toBe(true);
    });
    fireEvent.change(campo, { target: { value: "😀".repeat(1001) } });
    await usuario.click(screen.getByRole("button", { name: "Enviar" }));
    expect(await screen.findByText("A mensagem pode ter no máximo 1000 caracteres.")).toBeVisible();
    expect(campo).toHaveFocus();
  });

  it("desfazerExigeConfirmacaoELimpaConteudoEFoto", async () => {
    const usuario = userEvent.setup();
    const fetchFalso = responderConversa();
    const ambiente = ambienteDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambiente.wrapper,
    });
    await screen.findByText("mensagem 4");
    await usuario.click(screen.getByRole("button", { name: "Desfazer conexão" }));
    expect(fetchFalso.mock.calls.filter(([, opcoes]) => opcoes?.method === "DELETE")).toHaveLength(0);
    expect(screen.getByRole("button", { name: "Cancelar" })).toHaveFocus();
    await usuario.click(screen.getByRole("button", { name: "Desfazer" }));
    expect(await screen.findByText("Esta conexão não está mais disponível.")).toBeVisible();
    expect(screen.queryByText("mensagem 4")).not.toBeInTheDocument();
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "perfil"])).toBeUndefined();
  });

  it("denunciaMensagemUsaReferenciaSemSnapshot", async () => {
    const usuario = userEvent.setup();
    const fetchFalso = responderConversa();
    const ambiente = ambienteDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambiente.wrapper,
    });
    await screen.findByText("mensagem 4");
    const [denunciar] = screen.getAllByRole("button", { name: "Denunciar mensagem" });
    if (denunciar === undefined) throw new Error("ação de denúncia ausente");
    await usuario.click(denunciar);
    expect(screen.getByRole("dialog", { name: /denunciar/i })).toBeVisible();
    expect(screen.queryByText(/encerra o encontro/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/snapshot/i)).not.toBeInTheDocument();
    fetchFalso.mockResolvedValueOnce(jsonDaConexao({ registrada: true, id: "denuncia" }, 201));
    await usuario.click(screen.getByLabelText("Assédio ou ofensa"));
    await usuario.click(screen.getByRole("button", { name: "Enviar denúncia" }));
    expect(await screen.findByText("Denúncia enviada.")).toBeVisible();
    expect(screen.getByText("mensagem 4")).toBeVisible();
    const [, opcoes] = fetchFalso.mock.calls.find(([url]) => url === "/api/denuncias") ?? [];
    expect(opcoes?.body).toBe(
      JSON.stringify({
        motivo: "ASSEDIO",
        contexto: { tipo: "MENSAGEM_CONEXAO", id: "00000000-0000-4000-8000-000000000002" },
      }),
    );
  });

  it("tecladoMantemQuebraDeLinhaEEnvioExplicito", async () => {
    const usuario = userEvent.setup();
    const fetchFalso = responderConversa([]);
    const ambiente = ambienteDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambiente.wrapper,
    });
    const campo = await screen.findByRole("textbox", { name: "Mensagem" });
    await usuario.type(campo, "Olá{Enter}Lua");
    expect(campo).toHaveValue("Olá\nLua");
    expect(fetchFalso.mock.calls.filter(([, opcoes]) => opcoes?.method === "POST")).toHaveLength(0);
    await usuario.tab();
    expect(screen.getByRole("button", { name: "Enviar" })).toHaveFocus();
    await usuario.keyboard("{Enter}");
    await screen.findByText("mensagem 8");
  });

  it("denunciarLinkNoAvisoDeSaidaPreSelecionaSpamEGolpe", async () => {
    const usuario = userEvent.setup();
    const mensagemComLink = {
      ...mensagemDaConexao(2),
      segmentos: [
        { tipo: "TEXTO" as const, texto: "Veja ", url: null, dominio: null },
        {
          tipo: "LINK" as const,
          texto: "https://golpe.example/x",
          url: "https://golpe.example/x",
          dominio: "golpe.example",
        },
      ],
    };
    const fetchFalso = responderConversa([mensagemComLink]);
    const ambiente = ambienteDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambiente.wrapper,
    });

    await usuario.click(await screen.findByRole("button", { name: "golpe.example" }));
    const aviso = screen.getByRole("dialog", { name: "Você vai sair do Duora" });
    await usuario.click(within(aviso).getByRole("button", { name: "Denunciar link" }));

    const dialogoDenuncia = screen.getByRole("dialog", { name: "Denunciar comportamento" });
    expect(within(dialogoDenuncia).getByRole("radio", { name: "Spam ou golpe" })).toBeChecked();

    fetchFalso.mockResolvedValueOnce(jsonDaConexao({ registrada: true, id: "denuncia-link" }, 201));
    await usuario.click(within(dialogoDenuncia).getByRole("button", { name: "Enviar denúncia" }));

    expect(await screen.findByText("Denúncia enviada.")).toBeVisible();
    const [, opcoes] = fetchFalso.mock.calls.find(([url]) => url === "/api/denuncias") ?? [];
    expect(opcoes?.body).toBe(
      JSON.stringify({
        motivo: "SPAM_OU_GOLPE",
        contexto: { tipo: "MENSAGEM_CONEXAO", id: "00000000-0000-4000-8000-000000000002" },
      }),
    );
  });
});
