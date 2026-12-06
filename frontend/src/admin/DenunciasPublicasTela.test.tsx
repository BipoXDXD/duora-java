import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { DenunciasPublicasTela } from "./DenunciasPublicasTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("DenunciasPublicasTela", () => {
  it("filaVaziaMostraTextoHonesto", async () => {
    stubarFetchAdmin({
      "/api/admin/denuncias-publicas?pagina=0": { corpo: [] },
    });

    render(<DenunciasPublicasTela />);

    expect(await screen.findByText("Nenhuma denúncia pública aguardando análise.")).toBeInTheDocument();
  });

  it("exibeDenunciaPublicaEResolve", async () => {
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/denuncias-publicas?pagina=0": {
        corpo: [
          {
            id: "pub-1",
            motivo: "ABUSO_INFANTIL",
            severidade: "P0",
            descricao: "Perfil suspeito relatado externamente.",
            referencia: "perfil/abc",
            emailContato: "alguem@exemplo.com",
            criadaEm: "2026-12-06T00:00:00Z",
            prazo: "2026-12-06T04:00:00Z",
            vencida: false,
          },
        ],
      },
      "/api/admin/denuncias-publicas/pub-1/resolver": {
        corpo: { situacao: "RESOLVIDA", contaBanida: false, contaReativada: false },
      },
    });

    render(<DenunciasPublicasTela />);

    expect(await screen.findByText("Perfil suspeito relatado externamente.")).toBeInTheDocument();
    expect(screen.getByText("P0")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Resolver" }));
    const confirmar = screen.getAllByRole("button", { name: "Resolver" });
    await userEvent.click(confirmar[confirmar.length - 1] as HTMLElement);

    expect(await screen.findByText("Denúncia pública marcada como resolvida.")).toBeInTheDocument();
    expect(fetchFalso.mock.calls.map(([url]) => url)).toContain("/api/admin/denuncias-publicas/pub-1/resolver");
  });
});
