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

afterEach(() => vi.restoreAllMocks());

describe("preferências privadas da conversa", () => {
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
