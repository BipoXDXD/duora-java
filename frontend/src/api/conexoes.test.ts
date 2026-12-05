import { afterEach, describe, expect, it, vi } from "vitest";
import { enviarMensagemDaConexao, listarMensagensDaConexao, obterPerfilDaConexao } from "./conexoes";

afterEach(() => {
  vi.restoreAllMocks();
});

describe("API de conexões", () => {
  it("rejeitaSnapshotOuCamposPrivadosNoPerfil", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response(
        JSON.stringify({
          apelido: "Lua",
          idade: 28,
          intencao: ["AMIZADE"],
          bio: "",
          fotoUrl: null,
          pronomes: null,
          orientacao: null,
          verificado: true,
          contaId: "privado",
        }),
        { headers: { "Content-Type": "application/json" } },
      ),
    );
    await expect(obterPerfilDaConexao("conexao")).rejects.toMatchObject({ codigo: "RESPOSTA_INVALIDA" });
  });

  it("historicoEnviaSomenteCursorEscolhidoESinal", async () => {
    const falso = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response('{"mensagens":[]}', { headers: { "Content-Type": "application/json" } }));
    const controlador = new AbortController();
    expect(await listarMensagensDaConexao("conexao", { antes: 20 }, controlador.signal)).toEqual([]);
    expect(falso).toHaveBeenCalledWith(
      "/api/conexoes/conexao/mensagens?antes=20",
      expect.objectContaining({ signal: controlador.signal }),
    );
  });

  it("envioMantemChaveESomenteTextoNoCorpo", async () => {
    const falso = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response(
        JSON.stringify({
          id: "mensagem",
          seq: 2,
          minha: true,
          tipo: "TEXTO",
          segmentos: [{ tipo: "TEXTO", texto: "Olá", url: null, dominio: null }],
          encontroId: null,
          criadaEm: "2026-12-04T12:00:00Z",
        }),
        { status: 201, headers: { "Content-Type": "application/json" } },
      ),
    );
    await enviarMensagemDaConexao("conexao", "Olá", "intencao-estavel");
    const [url, opcoes] = falso.mock.calls[0] ?? [];
    expect(url).toBe("/api/conexoes/conexao/mensagens");
    expect(opcoes?.method).toBe("POST");
    expect(opcoes?.body).toBe('{"texto":"Olá"}');
    expect(new Headers(opcoes?.headers).get("Idempotency-Key")).toBe("intencao-estavel");
  });
});
