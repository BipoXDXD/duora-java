import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ambienteDaConexao, canalDaConexao, CONEXAO_ID, jsonDaConexao, PERFIL_DA_CONEXAO } from "../teste/conexao";
import { PerfilDaConexaoTela } from "./PerfilDaConexaoTela";

afterEach(() => {
  vi.restoreAllMocks();
});

describe("PerfilDaConexaoTela", () => {
  it("mostraPerfilLiberadoEFotoSemDadosPrivadosAdicionais", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(jsonDaConexao(PERFIL_DA_CONEXAO));
    render(<PerfilDaConexaoTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
      wrapper: ambienteDaConexao().wrapper,
    });
    expect(await screen.findByRole("heading", { name: "Lua" })).toBeVisible();
    expect(screen.getByText("28 anos")).toBeVisible();
    expect(screen.getByText("Gosto de caminhar.")).toBeVisible();
    expect(screen.getByRole("img", { name: "Foto de Lua" })).toHaveAttribute("src", "/api/fotos/foto-lua/nitida");
    expect(screen.getByRole("link", { name: "Voltar à conversa" })).toHaveAttribute("href", `/conexoes/${CONEXAO_ID}`);
  });

  it("perfilTardioAposRevogacaoNaoRestauraFoto", async () => {
    const ambiente = ambienteDaConexao();
    const eventos = canalDaConexao();
    let responder: ((resposta: Response) => void) | undefined;
    vi.spyOn(globalThis, "fetch").mockImplementation(
      () =>
        new Promise<Response>((resolve) => {
          responder = resolve;
        }),
    );
    render(<PerfilDaConexaoTela conexaoId={CONEXAO_ID} canalEventos={eventos.canal} />, { wrapper: ambiente.wrapper });
    await waitFor(() => {
      expect(responder).toBeDefined();
    });
    act(() => {
      eventos.emitir("conexao.desfeita", { conexaoId: CONEXAO_ID });
    });
    await screen.findByText("Esta conexão não está mais disponível.");
    await act(() => Promise.resolve(responder?.(jsonDaConexao(PERFIL_DA_CONEXAO))));
    expect(screen.queryByRole("img", { name: "Foto de Lua" })).not.toBeInTheDocument();
    expect(ambiente.cliente.getQueryData(["conexoes", CONEXAO_ID, "perfil"])).toBeUndefined();
  });
});
