import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ambienteDaConexao,
  canalDaConexao,
  CONEXAO_ID,
  jsonDaConexao,
  mensagemDaConexao,
  PERFIL_DA_CONEXAO,
  urlDoPedido,
} from "../teste/conexao";
import { ConversaTela } from "./ConversaTela";
import { esquecerASessao } from "../rotas/consultas";

const ENCONTRO = "22222222-2222-4222-8222-222222222222";
afterEach(() => {
  vi.restoreAllMocks();
  vi.useRealTimers();
  localStorage.clear();
});

function responder({
  recebido = false,
  referencia = ENCONTRO,
  disponivel = true,
}: {
  recebido?: boolean;
  referencia?: string | null;
  disponivel?: boolean;
} = {}) {
  return vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
    const url = urlDoPedido(entrada);
    if (url.endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
    if (url.endsWith("/proximo-passo"))
      return Promise.resolve(jsonDaConexao({ cenarioSugerido: "biblioteca", lembrete: null }));
    if (url.includes("/convites/")) return Promise.resolve(jsonDaConexao({ cenario: "biblioteca", disponivel }));
    if (url.includes("/mensagens"))
      return Promise.resolve(
        jsonDaConexao({
          mensagens: recebido
            ? [{ ...mensagemDaConexao(2), tipo: "CONVITE", segmentos: [], encontroId: referencia }]
            : [],
        }),
      );
    return Promise.resolve(jsonDaConexao([]));
  });
}

describe("convites protegidos da conversa", () => {
  it.each(["revogacao", "logout"])("respostaTardiaApos%sNaoPedeAssentoNemRecriaDados", async (corte) => {
    const falso = responder({ recebido: true });
    const padrao = falso.getMockImplementation();
    let liberarAceite: ((resposta: Response) => void) | undefined;
    let sinal: AbortSignal | null | undefined;
    falso.mockImplementation((entrada, opcoes) => {
      if (urlDoPedido(entrada).endsWith("/aceitar")) {
        sinal = opcoes?.signal;
        return new Promise<Response>((resolve) => {
          liberarAceite = resolve;
        });
      }
      return padrao?.(entrada, opcoes) ?? Promise.reject(new Error("Pedido sem resposta"));
    });
    const eventos = canalDaConexao();
    const ambiente = ambienteDaConexao();
    const usuario = userEvent.setup();
    const navegar = vi.fn();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} navegarParaPagina={navegar} />, {
      wrapper: ambiente.wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Entrar" }));
    act(() => {
      if (corte === "revogacao") eventos.emitir("conexao.desfeita", { conexaoId: CONEXAO_ID });
      else esquecerASessao(ambiente.cliente);
    });
    expect(sinal?.aborted).toBe(true);
    await act(() => Promise.resolve(liberarAceite?.(jsonDaConexao({ encontroId: ENCONTRO, cenario: "biblioteca" }))));
    expect(navegar).not.toHaveBeenCalled();
    expect(falso.mock.calls.some(([entrada]) => urlDoPedido(entrada).endsWith("/assento"))).toBe(false);
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "mensagens"])).toBeUndefined();
  });

  it("cartaoDeConviteEntraSomenteDepoisDoAssentoESemTokenNaUrl", async () => {
    const falso = responder({ recebido: true });
    const padrao = falso.getMockImplementation();
    let liberarAssento: (() => void) | undefined;
    const etapas: string[] = [];
    falso.mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/aceitar")) {
        etapas.push("aceitar");
        expect(new Headers(opcoes?.headers).get("Idempotency-Key")).toBeTruthy();
        return Promise.resolve(jsonDaConexao({ encontroId: ENCONTRO, cenario: "biblioteca" }));
      }
      if (url.endsWith("/assento")) {
        etapas.push("assento");
        expect(url).toBe(`/api/encontros/${ENCONTRO}/assento`);
        return new Promise<Response>((resolve) => {
          liberarAssento = () => {
            resolve(new Response(null, { status: 204 }));
          };
        });
      }
      return padrao?.(entrada, opcoes) ?? Promise.reject(new Error("Pedido sem resposta"));
    });
    const navegar = vi.fn((url: string) => etapas.push(url));
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} navegarParaPagina={navegar} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Entrar" }));
    await waitFor(() => {
      expect(etapas).toEqual(["aceitar", "assento"]);
    });
    expect(navegar).not.toHaveBeenCalled();
    await act(() => Promise.resolve(liberarAssento?.()));
    await waitFor(() => {
      expect(etapas).toEqual(["aceitar", "assento", "/encontro"]);
    });
  });

  it.each([
    { encontroId: "//host", cenario: "biblioteca" },
    { encontroId: "uuid-invalido", cenario: "biblioteca" },
    { encontroId: ENCONTRO, cenario: "biblioteca", convite: "privado" },
  ])("aceiteInvalidoNaoPedeAssentoNemNavega: %j", async (resposta) => {
    const falso = responder({ recebido: true });
    const padrao = falso.getMockImplementation();
    falso.mockImplementation((entrada, opcoes) =>
      urlDoPedido(entrada).endsWith("/aceitar")
        ? Promise.resolve(jsonDaConexao(resposta))
        : (padrao?.(entrada, opcoes) ?? Promise.reject(new Error("Pedido sem resposta"))),
    );
    const navegar = vi.fn();
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} navegarParaPagina={navegar} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Entrar" }));
    await screen.findByText("Não foi possível entrar no encontro. Tente de novo.");
    expect(navegar).not.toHaveBeenCalled();
    expect(falso.mock.calls.some(([entrada]) => urlDoPedido(entrada).endsWith("/assento"))).toBe(false);
  });

  it("agoraNaoEscondePorSeteDiasAposRecargaSemConteudoPrivadoPersistido", async () => {
    responder();
    const usuario = userEvent.setup();
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const local = vi.spyOn(Storage.prototype, "setItem");
    const inicio = Date.now();
    const agora = vi.spyOn(Date, "now").mockReturnValue(inicio);
    const montar = () => <ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />;
    const tela = render(montar(), { wrapper: ambiente.wrapper });
    await usuario.click(await screen.findByRole("button", { name: "Agora não" }));
    expect(screen.queryByRole("button", { name: "Convidar" })).not.toBeInTheDocument();
    tela.unmount();
    agora.mockReturnValue(inicio + 6 * 86_400_000);
    const segunda = render(montar(), { wrapper: ambienteDaConexao().wrapper });
    await screen.findByText("Nenhuma mensagem ainda.");
    expect(screen.queryByRole("button", { name: "Convidar" })).not.toBeInTheDocument();
    segunda.unmount();
    agora.mockReturnValue(inicio + 7 * 86_400_000);
    render(montar(), { wrapper: ambienteDaConexao().wrapper });
    expect(await screen.findByRole("button", { name: "Convidar" })).toBeVisible();
    expect(local).toHaveBeenCalled();
    expect(local.mock.calls.every(([, valor]) => !valor.includes("biblioteca") && !valor.includes("Lua"))).toBe(true);
    expect(local.mock.calls.some(([, valor]) => valor === String(inicio + 7 * 86_400_000))).toBe(true);
  });

  it("logoutIsolaRecusaDaProximaContaNoMesmoAparelho", async () => {
    responder();
    const usuario = userEvent.setup();
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    const tela = render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
      wrapper: ambiente.wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Agora não" }));
    tela.unmount();
    esquecerASessao(ambiente.cliente);
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    expect(await screen.findByRole("button", { name: "Convidar" })).toBeVisible();
  });

  it("armazenamentoBloqueadoMantemAgoraNaoOperavel", async () => {
    responder();
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("Bloqueado", "SecurityError");
    });
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Agora não" }));
    expect(screen.queryByRole("button", { name: "Convidar" })).not.toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Mensagem" })).toBeVisible();
    expect(screen.getByRole("textbox", { name: "Mensagem" })).toHaveFocus();
  });

  it("revogacaoLimpaRecusaPersistidaDaConexao", async () => {
    responder();
    const usuario = userEvent.setup();
    const eventos = canalDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Agora não" }));
    expect(Object.keys(localStorage).some((chave) => chave.includes(CONEXAO_ID))).toBe(true);
    act(() => {
      eventos.emitir("conexao.desfeita", { conexaoId: CONEXAO_ID });
    });
    expect(await screen.findByRole("heading", { name: "Conexão indisponível" })).toBeVisible();
    expect(Object.keys(localStorage).some((chave) => chave.includes(CONEXAO_ID))).toBe(false);
  });

  it.each(["//host", '{"ate":1797000000000,"texto":"privado"}', "9999999999999", "0"])(
    "recusaAdulteradaNaoOcultaSugestao: %s",
    async (bruto) => {
      responder();
      const usuario = userEvent.setup();
      const eventos = canalDaConexao();
      const tela = render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
        wrapper: ambienteDaConexao().wrapper,
      });
      await usuario.click(await screen.findByRole("button", { name: "Agora não" }));
      const chave = Object.keys(localStorage).find((item) => item.includes(CONEXAO_ID));
      expect(chave).toBeDefined();
      tela.unmount();
      if (chave !== undefined) localStorage.setItem(chave, bruto);
      render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
        wrapper: ambienteDaConexao().wrapper,
      });
      expect(await screen.findByRole("button", { name: "Convidar" })).toBeVisible();
    },
  );

  it("timeoutDoConviteMantemChaveEReenvioIncorporaMensagemSemMoverCursor", async () => {
    const falso = responder();
    const padrao = falso.getMockImplementation();
    const chaves: (string | null)[] = [];
    falso.mockImplementation((entrada, opcoes) => {
      if (urlDoPedido(entrada).endsWith("/convites")) {
        chaves.push(new Headers(opcoes?.headers).get("Idempotency-Key"));
        expect(opcoes?.body).toBe('{"cenario":"biblioteca"}');
        if (chaves.length === 1) return Promise.reject(new TypeError("timeout"));
        return Promise.resolve(
          jsonDaConexao({ ...mensagemDaConexao(4, true), tipo: "CONVITE", segmentos: [], encontroId: ENCONTRO }, 201),
        );
      }
      return padrao?.(entrada, opcoes) ?? Promise.reject(new Error("Pedido sem resposta"));
    });
    const usuario = userEvent.setup();
    const eventos = canalDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await usuario.click(await screen.findByRole("button", { name: "Convidar" }));
    await screen.findByText("Não foi possível enviar o convite. Tente de novo.");
    await usuario.click(screen.getByRole("button", { name: "Convidar" }));
    expect(await screen.findByText("Convite enviado.")).toBeVisible();
    expect(chaves).toHaveLength(2);
    expect(chaves[0]).toBeTruthy();
    expect(chaves[1]).toBe(chaves[0]);
    expect(screen.queryByRole("button", { name: "Entrar" })).not.toBeInTheDocument();
    act(() => {
      eventos.emitir("chat.conexao.mensagem", { conexaoId: CONEXAO_ID, mensagemId: "m", seq: 4 });
    });
    await waitFor(() => {
      expect(falso.mock.calls.some(([entrada]) => urlDoPedido(entrada).endsWith("?depois=0"))).toBe(true);
    });
  });

  it.each([null, "//host/privado", "https://host/privado", "uuid-invalido"])(
    "referenciaInvalidaNuncaOfereceEntrada: %s",
    async (referencia) => {
      const falso = responder({ recebido: true, referencia });
      render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
        wrapper: ambienteDaConexao().wrapper,
      });
      expect(await screen.findByText("Convite indisponível.")).toBeVisible();
      expect(screen.queryByRole("button", { name: "Entrar" })).not.toBeInTheDocument();
      expect(falso.mock.calls.some(([entrada]) => urlDoPedido(entrada).includes("/convites/"))).toBe(false);
    },
  );

  it("conviteExpiradoOu404SoDesabilitaCartaoSemRevogarConversa", async () => {
    const falso = responder({ recebido: true });
    const padrao = falso.getMockImplementation();
    falso.mockImplementation((entrada, opcoes) =>
      urlDoPedido(entrada).includes("/convites/")
        ? Promise.resolve(jsonDaConexao({ codigo: "CONVITE_INVALIDO" }, 404))
        : (padrao?.(entrada, opcoes) ?? Promise.reject(new Error("Pedido sem resposta"))),
    );
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    expect(await screen.findByText("Convite indisponível.")).toBeVisible();
    expect(screen.getByRole("textbox", { name: "Mensagem" })).toBeVisible();
    expect(screen.queryByRole("heading", { name: "Conexão indisponível" })).not.toBeInTheDocument();
  });
});
