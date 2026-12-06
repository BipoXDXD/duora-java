import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CasosTela } from "./CasosTela";
import { ProvedorDeNavegacaoAdmin } from "./navegacao";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("CasosTela", () => {
  it("listaVaziaMostraTextoHonesto", async () => {
    stubarFetchAdmin({
      "/api/admin/casos?pagina=0": { corpo: [] },
    });

    render(<CasosTela />);

    expect(await screen.findByText("Nenhum caso aberto.")).toBeInTheDocument();
  });

  it("abreCasoManualENavegaParaDetalhe", async () => {
    const navegar = vi.fn();
    stubarFetchAdmin({
      "/api/admin/casos?pagina=0": {
        corpo: [
          {
            id: "caso-1",
            imagemId: "img-1",
            origem: "DENUNCIA",
            contaSuspeita: "conta-1",
            denunciaId: "den-1",
            protocolo: null,
            reportadoEm: null,
            materialApagadoEm: null,
            criadoEm: "2026-12-06T00:00:00Z",
          },
        ],
      },
      "/api/admin/casos": { status: 201, corpo: { id: "caso-novo" } },
    });

    render(
      <ProvedorDeNavegacaoAdmin
        valor={{
          caminhoAtual: "/admin/casos",
          Link: ({ to, children, ...resto }) => (
            <a href={to} {...resto}>
              {children}
            </a>
          ),
          Outlet: () => null,
          navegar,
          parametroId: () => "",
        }}
      >
        <CasosTela />
      </ProvedorDeNavegacaoAdmin>,
    );

    expect(await screen.findByRole("link", { name: "Abrir caso" })).toHaveAttribute("href", "/admin/casos/caso-1");

    await userEvent.type(screen.getByLabelText("ID da imagem"), "img-manual");
    await userEvent.click(screen.getByRole("button", { name: "Abrir caso P0" }));

    await vi.waitFor(() => {
      expect(navegar).toHaveBeenCalledWith("/admin/casos/caso-novo");
    });
  });
});
