import { afterEach, describe, expect, it, vi } from "vitest";
import {
  aceitarConviteDaConversa,
  alterarAvisos,
  analisarPreferenciasDaConexao,
  convidarNaConversa,
  listarConexoes,
  obterConviteDaConexao,
  obterProximoPasso,
  ocultarConversa,
} from "./conexoes";
import { CONEXAO_ID, jsonDaConexao, mensagemDaConexao, urlDoPedido } from "../teste/conexao";

const ENCONTRO = "22222222-2222-4222-8222-222222222222";
afterEach(() => vi.restoreAllMocks());

describe("contratos HTTP das extensões", () => {
  it("preferenciasUsamMetodosCorposESinalDoContrato", async () => {
    const falso = vi
      .spyOn(globalThis, "fetch")
      .mockImplementation((entrada) =>
        urlDoPedido(entrada).includes("?")
          ? Promise.resolve(jsonDaConexao([]))
          : Promise.resolve(new Response(null, { status: 204 })),
      );
    const controlador = new AbortController();
    await ocultarConversa(CONEXAO_ID, true, controlador.signal);
    await ocultarConversa(CONEXAO_ID, false, controlador.signal);
    await alterarAvisos(CONEXAO_ID, false, controlador.signal);
    await listarConexoes(controlador.signal, true);
    expect(falso.mock.calls.map(([url, opcoes]) => [url, opcoes?.method, opcoes?.body])).toEqual([
      [`/api/conexoes/${CONEXAO_ID}/ocultar`, "POST", undefined],
      [`/api/conexoes/${CONEXAO_ID}/ocultar`, "DELETE", undefined],
      [`/api/conexoes/${CONEXAO_ID}/avisos`, "PUT", '{"ativos":false}'],
      ["/api/conexoes?ocultas=true", "GET", undefined],
    ]);
    expect(falso.mock.calls.every(([, opcoes]) => opcoes?.signal === controlador.signal)).toBe(true);
  });

  it("eventosDePreferenciasAceitamSomenteReferenciaValida", () => {
    expect(analisarPreferenciasDaConexao({ conexaoId: CONEXAO_ID })).toEqual({ conexaoId: CONEXAO_ID });
    for (const dados of [{ conexaoId: "//host" }, { conexaoId: CONEXAO_ID, avisos: false }, null])
      expect(analisarPreferenciasDaConexao(dados)).toBeNull();
  });

  it("convitesTransportamChaveEstavelSemToken", async () => {
    const falso = vi.spyOn(globalThis, "fetch").mockImplementation((entrada) => {
      const url = urlDoPedido(entrada);
      if (url.endsWith("/aceitar")) return Promise.resolve(jsonDaConexao({ encontroId: ENCONTRO, cenario: "terraco" }));
      if (url.endsWith("/proximo-passo"))
        return Promise.resolve(jsonDaConexao({ cenarioSugerido: null, lembrete: null }));
      if (url.endsWith(ENCONTRO)) return Promise.resolve(jsonDaConexao({ cenario: "terraco", disponivel: true }));
      return Promise.resolve(
        jsonDaConexao({ ...mensagemDaConexao(2, true), tipo: "CONVITE", encontroId: ENCONTRO }, 201),
      );
    });
    const sinal = new AbortController().signal;
    await obterProximoPasso(CONEXAO_ID, sinal);
    await obterConviteDaConexao(CONEXAO_ID, ENCONTRO, sinal);
    await convidarNaConversa(CONEXAO_ID, "terraco", "intencao-criar", sinal);
    await aceitarConviteDaConversa(CONEXAO_ID, ENCONTRO, "intencao-entrar", sinal);
    expect(falso.mock.calls[2]?.[1]?.body).toBe('{"cenario":"terraco"}');
    expect(new Headers(falso.mock.calls[2]?.[1]?.headers).get("Idempotency-Key")).toBe("intencao-criar");
    expect(new Headers(falso.mock.calls[3]?.[1]?.headers).get("Idempotency-Key")).toBe("intencao-entrar");
    expect(falso.mock.calls[3]?.[1]?.body).toBeUndefined();
    expect(falso.mock.calls.every(([, opcoes]) => opcoes?.signal === sinal)).toBe(true);
  });

  it.each([
    { cenarioSugerido: "//host", lembrete: null },
    { cenarioSugerido: "terraco", lembrete: null, texto: "privado" },
    { cenarioSugerido: "terraco", lembrete: "CADENCIA_INVENTADA" },
  ])("sugestaoInvalidaNaoExibeConteudo: %j", async (dados) => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(jsonDaConexao(dados));
    await expect(obterProximoPasso(CONEXAO_ID)).rejects.toMatchObject({ codigo: "RESPOSTA_INVALIDA" });
  });
});
