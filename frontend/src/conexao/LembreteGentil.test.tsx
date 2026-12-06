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
import { listarConexoes } from "../api/conexoes";
import { ConexoesTela } from "./ConexoesTela";
import { ConversaTela } from "./ConversaTela";

const AGORA = Date.parse("2026-12-05T15:00:00Z");
const CONTINUACAO = "Quer continuar? Se não quiser, tudo bem: você pode desfazer a conexão.";
type Tipo = "PRIMEIRA_MENSAGEM" | "SUA_VEZ" | null;
afterEach(() => {
  vi.restoreAllMocks();
});

function responder(
  lembreteInicial: Tipo,
  {
    apelido = "Lua",
    ultimaMensagemEm = "2026-12-02T15:00:00Z",
  }: {
    apelido?: string;
    ultimaMensagemEm?: string | null;
  } = {},
) {
  vi.spyOn(Date, "now").mockReturnValue(AGORA);
  let lembrete = lembreteInicial;
  let consultas = 0;
  const falso = vi.spyOn(globalThis, "fetch").mockImplementation((entrada, opcoes) => {
    const url = urlDoPedido(entrada);
    if (url.endsWith("/perfil")) return Promise.resolve(jsonDaConexao(PERFIL_DA_CONEXAO));
    if (url.endsWith("/proximo-passo")) {
      consultas += 1;
      return Promise.resolve(jsonDaConexao({ cenarioSugerido: null, lembrete }));
    }
    if (url.endsWith("/mensagens") && opcoes?.method === "POST") {
      lembrete = null;
      return Promise.resolve(jsonDaConexao(mensagemDaConexao(2, true), 201));
    }
    if (url.includes("/mensagens")) return Promise.resolve(jsonDaConexao({ mensagens: [] }));
    return Promise.resolve(
      jsonDaConexao(
        url.endsWith("?ocultas=true")
          ? []
          : [
              {
                id: CONEXAO_ID,
                apelido,
                fotoUrl: null,
                naoLidas: 0,
                ultimaMensagemEm,
                ultimaMensagem: null,
                oculta: false,
                avisos: true,
                lembrete,
              },
            ],
      ),
    );
  });
  return {
    falso,
    consultas: () => consultas,
    resolver: () => {
      lembrete = null;
    },
  };
}

describe("lembrete gentil autorizado", () => {
  it("primeiraMensagemApareceMesmoSemCenarioNovoESemDuplicarDesfazer", async () => {
    responder("PRIMEIRA_MENSAGEM", { ultimaMensagemEm: null });
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    expect(await screen.findByText("Vocês se conectaram. Que tal dizer oi?")).toBeVisible();
    expect(screen.getAllByRole("button", { name: "Desfazer conexão" })).toHaveLength(1);
    expect(screen.queryByRole("button", { name: "Convidar" })).not.toBeInTheDocument();
  });

  it("suaVezUsaSomenteNomeEInstanteAutorizadosSemCalcularElegibilidade", async () => {
    responder("SUA_VEZ");
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    expect(await screen.findByText(`Lua respondeu há 3 dias. ${CONTINUACAO}`)).toBeVisible();
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole("textbox", { name: "Mensagem" }));
    expect(screen.getByRole("textbox", { name: "Mensagem" })).toHaveFocus();
    await usuario.tab();
    expect(screen.getByRole("button", { name: "Enviar" })).toHaveFocus();
  });

  it.each([null, "instante-invalido", "2026-12-08T15:00:00Z"])(
    "semInstanteValidoNaoInventaIdade (%s)",
    async (ultimaMensagemEm) => {
      responder("SUA_VEZ", { ultimaMensagemEm });
      render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
        wrapper: ambienteDaConexao().wrapper,
      });
      expect(await screen.findByText(CONTINUACAO)).toBeVisible();
      expect(screen.queryByText(/respondeu há/)).not.toBeInTheDocument();
    },
  );

  it("semNomeAutorizadoNaoInventaNome", async () => {
    responder("SUA_VEZ", { apelido: "" });
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    expect(await screen.findByText(CONTINUACAO)).toBeVisible();
    expect(screen.queryByText(/respondeu há/)).not.toBeInTheDocument();
  });

  it("lembreteNullNuncaEInferidoPelaIdadeDaConversa", async () => {
    responder(null, { ultimaMensagemEm: "2020-01-01T12:00:00Z" });
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await screen.findByText("Nenhuma mensagem ainda.");
    expect(screen.queryByText(/Que tal dizer oi|Quer continuar/)).not.toBeInTheDocument();
  });

  it("envioProprioConsultaAutoridadeERemovePendenciaResolvida", async () => {
    const servidor = responder("PRIMEIRA_MENSAGEM", { ultimaMensagemEm: null });
    const usuario = userEvent.setup();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await screen.findByText("Vocês se conectaram. Que tal dizer oi?");
    const antes = servidor.consultas();
    await usuario.type(screen.getByRole("textbox", { name: "Mensagem" }), "Oi!");
    await usuario.click(screen.getByRole("button", { name: "Enviar" }));
    await waitFor(() => {
      expect(servidor.consultas()).toBeGreaterThan(antes);
      expect(screen.queryByText("Vocês se conectaram. Que tal dizer oi?")).not.toBeInTheDocument();
    });
  });

  it("reconectarReconsultaLembreteSemNovoCanal", async () => {
    const servidor = responder("PRIMEIRA_MENSAGEM", { ultimaMensagemEm: null });
    const eventos = canalDaConexao();
    render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    await screen.findByText("Vocês se conectaram. Que tal dizer oi?");
    const antes = servidor.consultas();
    servidor.resolver();
    act(() => {
      eventos.reconectar();
    });
    await waitFor(() => {
      expect(servidor.consultas()).toBeGreaterThan(antes);
      expect(screen.queryByText("Vocês se conectaram. Que tal dizer oi?")).not.toBeInTheDocument();
    });
  });

  it("listaMostraSelosAutorizadosEOcultasEmSecaoPropria", async () => {
    vi.spyOn(globalThis, "fetch").mockImplementation((entrada) =>
      Promise.resolve(
        jsonDaConexao([
          {
            id: CONEXAO_ID,
            apelido: "Lua",
            fotoUrl: null,
            naoLidas: 2,
            ultimaMensagemEm: null,
            ultimaMensagem: null,
            oculta: urlDoPedido(entrada).endsWith("?ocultas=true"),
            avisos: true,
            lembrete: urlDoPedido(entrada).endsWith("?ocultas=true") ? "PRIMEIRA_MENSAGEM" : "SUA_VEZ",
          },
        ]),
      ),
    );
    const usuario = userEvent.setup();
    render(<ConexoesTela canalEventos={canalDaConexao().canal} />, { wrapper: ambienteDaConexao().wrapper });
    expect(await screen.findByText("Sua vez")).toBeVisible();
    expect(screen.queryByText("Diga oi")).not.toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Conversas ocultas" }));
    expect(await screen.findByText("Diga oi")).toBeVisible();
  });

  it("resumoRecusaTipoDeLembreteForaDoContrato", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      jsonDaConexao([
        {
          id: CONEXAO_ID,
          apelido: "Lua",
          fotoUrl: null,
          naoLidas: 0,
          ultimaMensagemEm: null,
          ultimaMensagem: null,
          oculta: false,
          avisos: true,
          lembrete: "COBRANCA_INVENTADA",
        },
      ]),
    );
    await expect(listarConexoes()).rejects.toMatchObject({ codigo: "RESPOSTA_INVALIDA" });
  });
});
