import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ambienteDaConexao,
  canalDaConexao,
  CONEXAO_ID,
  jsonDaConexao,
  PERFIL_DA_CONEXAO,
  urlDoPedido,
} from "../teste/conexao";
import { ConexoesTela } from "./ConexoesTela";
import { ConversaTela } from "./ConversaTela";
import { esquecerASessao } from "../rotas/consultas";
import { PreferenciasDaConversa } from "./PreferenciasDaConversa";

afterEach(() => vi.restoreAllMocks());

describe("preferências privadas da conversa", () => {
  it("trocaDeConexaoNaoDeixaRespostaAntigaLiberarPedidoMaisNovo", async () => {
    const novaConexao = "33333333-3333-4333-8333-333333333333";
    const avisos = new Map([
      [CONEXAO_ID, true],
      [novaConexao, true],
    ]);
    const pedidos: { sinal: AbortSignal | null | undefined; confirmar: () => void }[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/avisos"))
        return new Promise<Response>((resolve) => {
          const id = url.includes(novaConexao) ? novaConexao : CONEXAO_ID;
          pedidos.push({
            sinal: opcoes?.signal,
            confirmar: () => {
              avisos.set(id, false);
              resolve(new Response(null, { status: 204 }));
            },
          });
        });
      return Promise.resolve(
        jsonDaConexao(
          url.endsWith("?ocultas=true")
            ? []
            : [...avisos].map(([id, ativos]) => ({
                id,
                apelido: "Lua",
                fotoUrl: null,
                naoLidas: 0,
                ultimaMensagemEm: null,
                ultimaMensagem: null,
                oculta: false,
                avisos: ativos,
                lembrete: null,
              })),
        ),
      );
    });
    const usuario = userEvent.setup();
    const eventos = canalDaConexao();
    const tela = render(<PreferenciasDaConversa id={CONEXAO_ID} eventos={eventos.canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await usuario.click(screen.getByRole("button", { name: "Opções da conversa" }));
    const controle = await screen.findByRole("switch", { name: "Avisos desta conversa" });
    await waitFor(() => {
      expect(controle).not.toHaveAttribute("aria-disabled", "true");
    });
    await usuario.click(controle);
    expect(pedidos).toHaveLength(1);
    tela.rerender(<PreferenciasDaConversa id={novaConexao} eventos={eventos.canal} />);
    expect(pedidos[0]?.sinal?.aborted).toBe(true);
    expect(controle).not.toHaveAttribute("aria-disabled", "true");
    await usuario.click(controle);
    expect(pedidos).toHaveLength(2);
    expect(controle).toHaveAttribute("aria-disabled", "true");
    await act(() => Promise.resolve(pedidos[0]?.confirmar()));
    expect(controle).toHaveAttribute("aria-disabled", "true");
    expect(pedidos[1]?.sinal?.aborted).toBe(false);
    await act(() => Promise.resolve(pedidos[1]?.confirmar()));
    await waitFor(() => {
      expect(controle).not.toBeChecked();
      expect(controle).not.toHaveAttribute("aria-disabled", "true");
    });
  });

  it("revogarXPreservaPreferenciaPendenteEmYEControlesContinuamReutilizaveis", async () => {
    const outraConexao = "22222222-2222-4222-8222-222222222222";
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    ambiente.cliente.setQueryDefaults(["conexoes", outraConexao, "sugestao-adiada"], { gcTime: Infinity });
    ambiente.cliente.setQueryData(["conexoes", outraConexao, "sugestao-adiada", "terraco"], Date.now() + 86_400_000);
    let avisos = true;
    let confirmarPreferencia: (() => void) | undefined;
    const sinais: (AbortSignal | null | undefined)[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
      if (url.endsWith("/proximo-passo"))
        return Promise.resolve(jsonDaConexao({ cenarioSugerido: null, lembrete: null }));
      if (url.includes("/mensagens")) return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      if (url.endsWith("/avisos")) {
        sinais.push(opcoes?.signal);
        if (sinais.length === 1)
          return new Promise<Response>((resolve) => {
            confirmarPreferencia = () => {
              avisos = false;
              resolve(new Response(null, { status: 204 }));
            };
          });
        avisos = true;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      return Promise.resolve(
        jsonDaConexao(
          url.endsWith("?ocultas=true")
            ? []
            : [
                {
                  id: CONEXAO_ID,
                  apelido: "Lua",
                  fotoUrl: null,
                  naoLidas: 0,
                  ultimaMensagemEm: null,
                  ultimaMensagem: null,
                  oculta: false,
                  avisos,
                  lembrete: null,
                },
              ],
        ),
      );
    });
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, { wrapper: ambiente.wrapper });
    await screen.findByText("Nenhuma mensagem ainda.");
    await usuario.click(screen.getByRole("button", { name: "Opções da conversa" }));
    const controle = await screen.findByRole("switch", { name: "Avisos desta conversa" });
    await usuario.click(controle);
    expect(controle).toHaveAttribute("aria-disabled", "true");
    act(() => {
      eventos.emitir("conexao.desfeita", { conexaoId: outraConexao });
    });
    expect(ambiente.cliente.getQueryData(["conexoes", outraConexao, "sugestao-adiada", "terraco"])).toBeUndefined();
    expect(sinais[0]?.aborted).toBe(false);
    await act(() => Promise.resolve(confirmarPreferencia?.()));
    await waitFor(() => {
      expect(controle).not.toBeChecked();
      expect(controle).not.toHaveAttribute("aria-disabled", "true");
    });
    await usuario.click(controle);
    await waitFor(() => {
      expect(controle).toBeChecked();
    });
    expect(sinais).toHaveLength(2);
    expect(sinais[1]?.aborted).toBe(false);
    expect(screen.queryByRole("heading", { name: "Conexão indisponível" })).not.toBeInTheDocument();
  });

  it.each(["revogacao", "logout"])("preferenciaTardiaApos%sContinuaCanceladaSemRecriarDados", async (corte) => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    let sinal: AbortSignal | null | undefined;
    let confirmarPreferencia: ((resposta: Response) => void) | undefined;
    let consultas = 0;
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
      if (url.endsWith("/proximo-passo"))
        return Promise.resolve(jsonDaConexao({ cenarioSugerido: null, lembrete: null }));
      if (url.includes("/mensagens")) return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      if (url.endsWith("/avisos")) {
        sinal = opcoes?.signal;
        return new Promise<Response>((resolve) => {
          confirmarPreferencia = resolve;
        });
      }
      consultas += 1;
      return Promise.resolve(
        jsonDaConexao(
          url.endsWith("?ocultas=true")
            ? []
            : [
                {
                  id: CONEXAO_ID,
                  apelido: "Lua",
                  fotoUrl: null,
                  naoLidas: 0,
                  ultimaMensagemEm: null,
                  ultimaMensagem: null,
                  oculta: false,
                  avisos: true,
                  lembrete: null,
                },
              ],
        ),
      );
    });
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, { wrapper: ambiente.wrapper });
    await screen.findByText("Nenhuma mensagem ainda.");
    await usuario.click(screen.getByRole("button", { name: "Opções da conversa" }));
    await usuario.click(await screen.findByRole("switch", { name: "Avisos desta conversa" }));
    act(() => {
      if (corte === "revogacao") eventos.emitir("conexao.desfeita", { conexaoId: CONEXAO_ID });
      else esquecerASessao(ambiente.cliente);
    });
    expect(sinal?.aborted).toBe(true);
    const consultasAposCorte = consultas;
    await act(() => Promise.resolve(confirmarPreferencia?.(new Response(null, { status: 204 }))));
    expect(consultas).toBe(consultasAposCorte);
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "mensagens"])).toBeUndefined();
    for (const [, dados] of ambiente.cliente.getQueriesData<{ id: string }[]>({ queryKey: ["conexoes", "lista"] }))
      expect(dados?.some((item) => item.id === CONEXAO_ID) ?? false).toBe(false);
  });

  it("menuPreservaIndependenciaDeOcultarEAvisosERestauraFoco", async () => {
    let oculta = false;
    let avisos = true;
    const chamadas: { url: string; metodo: string | undefined; corpo: BodyInit | null | undefined }[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
      const url = urlDoPedido(entrada);
      chamadas.push({ url, metodo: opcoes?.method, corpo: opcoes?.body });
      if (url.endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
      if (url.endsWith("/proximo-passo"))
        return Promise.resolve(jsonDaConexao({ cenarioSugerido: null, lembrete: null }));
      if (url.endsWith("/ocultar")) {
        oculta = opcoes?.method === "POST";
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      if (url.endsWith("/avisos")) {
        avisos = false;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      if (url.includes("/mensagens")) return Promise.resolve(jsonDaConexao({ mensagens: [] }));
      return Promise.resolve(
        jsonDaConexao(
          url.endsWith("?ocultas=true") === oculta
            ? [
                {
                  id: CONEXAO_ID,
                  apelido: "Lua",
                  fotoUrl: null,
                  naoLidas: 0,
                  ultimaMensagemEm: null,
                  ultimaMensagem: null,
                  oculta,
                  avisos,
                  lembrete: null,
                },
              ]
            : [],
        ),
      );
    });
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await screen.findByText("Nenhuma mensagem ainda.");
    const opcoes = screen.getByRole("button", { name: "Opções da conversa" });
    await usuario.click(opcoes);
    await usuario.click(await screen.findByRole("switch", { name: "Avisos desta conversa" }));
    await waitFor(() => expect(screen.getByRole("switch")).not.toBeChecked());
    await usuario.click(screen.getByRole("button", { name: "Ocultar conversa" }));
    await waitFor(() => expect(opcoes).toHaveAttribute("aria-expanded", "false"));
    expect(opcoes).toHaveFocus();
    await usuario.click(opcoes);
    expect(await screen.findByRole("button", { name: "Mostrar conversa" })).toBeVisible();
    expect(screen.getByRole("switch")).not.toBeChecked();
    await usuario.keyboard("{Escape}");
    expect(opcoes).toHaveFocus();
    expect(chamadas.filter((item) => item.url.endsWith("/avisos"))).toContainEqual({
      url: `/api/conexoes/${CONEXAO_ID}/avisos`,
      metodo: "PUT",
      corpo: '{"ativos":false}',
    });
    expect(chamadas.filter((item) => item.url.endsWith("/ocultar"))[0]?.metodo).toBe("POST");
    expect(chamadas.some((item) => item.url.endsWith("/lidas"))).toBe(false);
  });

  it("mensagemNovaMantemSecaoOcultaEPreferenciasSoInvalidamAbasProprias", async () => {
    const eventos = canalDaConexao();
    let consultasOcultas = 0;
    let naoLidas = 1;
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      if (urlDoPedido(entrada).endsWith("?ocultas=true")) {
        consultasOcultas += 1;
        return Promise.resolve(
          jsonDaConexao([
            {
              id: CONEXAO_ID,
              apelido: "Lua",
              fotoUrl: null,
              naoLidas,
              ultimaMensagemEm: null,
              ultimaMensagem: "Mensagem privada",
              oculta: true,
              avisos: true,
              lembrete: null,
            },
          ]),
        );
      }
      return Promise.resolve(jsonDaConexao([]));
    });
    const usuario = userEvent.setup();
    render(<ConexoesTela canalEventos={eventos.canal} />, { wrapper: ambienteDaConexao().wrapper });
    await screen.findByText("Suas conexões vão aparecer aqui depois de um sim mútuo.");
    expect(screen.queryByText("Mensagem privada")).not.toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Conversas ocultas" }));
    expect(await screen.findByText("1 não lida")).toBeVisible();
    naoLidas = 2;
    act(() => {
      eventos.emitir("chat.conexao.mensagem", { conexaoId: CONEXAO_ID, mensagemId: "m", seq: 2 });
    });
    expect(await screen.findByText("2 não lidas")).toBeVisible();
    const anteriores = consultasOcultas;
    act(() => {
      eventos.emitir("conexao.preferencias", { conexaoId: CONEXAO_ID, contaId: "outra" });
    });
    expect(consultasOcultas).toBe(anteriores);
    act(() => {
      eventos.emitir("conexao.preferencias", { conexaoId: CONEXAO_ID });
    });
    await waitFor(() => {
      expect(consultasOcultas).toBeGreaterThan(anteriores);
    });
    await usuario.click(screen.getByRole("button", { name: "Conversas ocultas" }));
    expect(screen.queryByText("Mensagem privada")).not.toBeInTheDocument();
  });
});
