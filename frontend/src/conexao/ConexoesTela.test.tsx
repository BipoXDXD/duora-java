import { act, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ambienteDaConexao, canalDaConexao, CONEXAO_ID, jsonDaConexao } from "../teste/conexao";
import { ConexoesTela } from "./ConexoesTela";

afterEach(() => {
  vi.restoreAllMocks();
});

describe("ConexoesTela", () => {
  it("conexaoSemMensagensAbreConversaENaoLidasSoProprias", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      jsonDaConexao([
        {
          id: CONEXAO_ID,
          apelido: "Lua",
          fotoUrl: null,
          naoLidas: 2,
          ultimaMensagemEm: null,
          ultimaMensagem: null,
          oculta: false,
          avisos: true,
          lembrete: null,
        },
      ]),
    );
    render(<ConexoesTela canalEventos={canalDaConexao().canal} />, { wrapper: ambienteDaConexao().wrapper });
    expect(await screen.findByRole("link", { name: /Lua/ })).toHaveAttribute("href", `/conexoes/${CONEXAO_ID}`);
    expect(screen.getByText("2 não lidas")).toBeVisible();
    expect(screen.getByText("Comece a conversa.")).toBeVisible();
  });

  it("revogacaoTiraResumoEFotoDaLista", async () => {
    const eventos = canalDaConexao();
    vi.spyOn(globalThis, "fetch").mockImplementation(() =>
      Promise.resolve(
        jsonDaConexao([
          {
            id: CONEXAO_ID,
            apelido: "Lua",
            fotoUrl: "/api/fotos/lua/nitida",
            naoLidas: 0,
            ultimaMensagemEm: null,
            ultimaMensagem: null,
            oculta: false,
            avisos: true,
            lembrete: null,
          },
        ]),
      ),
    );
    render(<ConexoesTela canalEventos={eventos.canal} />, { wrapper: ambienteDaConexao().wrapper });
    await screen.findByRole("link", { name: /Lua/ });
    act(() => {
      eventos.emitir("conexao.desfeita", { conexaoId: CONEXAO_ID });
    });
    expect(await screen.findByText("Suas conexões vão aparecer aqui depois de um sim mútuo.")).toBeVisible();
    expect(screen.queryByRole("img", { name: "Foto de Lua" })).not.toBeInTheDocument();
  });
});
