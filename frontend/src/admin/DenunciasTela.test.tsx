import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { DenunciasTela } from "./DenunciasTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("DenunciasTela", () => {
  it("filaVaziaMostraTextoHonesto", async () => {
    stubarFetchAdmin({
      "/api/admin/denuncias?pagina=0": { corpo: [] },
    });

    render(<DenunciasTela />);

    expect(await screen.findByText("Nenhuma denúncia aguardando análise.")).toBeInTheDocument();
  });

  it("vencidaTemSeloEPaginaProxima", async () => {
    const duasHorasAtras = new Date(Date.now() - 2 * 3_600_000 - 5_000).toISOString();
    const vinteItens = Array.from({ length: 20 }, (_, indice) => ({
      id: `den-${String(indice)}`,
      motivo: indice === 0 ? "PARECE_MENOR" : "ASSEDIO",
      severidade: indice === 0 ? "P0" : "P1",
      origem: indice === 0 ? "TRIAGEM" : "PESSOA",
      denunciadoApelido: `Pessoa-${String(indice)}`,
      criadaEm: duasHorasAtras,
      prazo: "2026-12-06T10:00:00Z",
      vencida: indice === 0,
      contexto: "ENCONTRO",
    }));

    const fetchFalso = stubarFetchAdmin({
      "/api/admin/denuncias?pagina=0": { corpo: vinteItens },
      "/api/admin/denuncias?pagina=1": { corpo: [] },
    });

    render(<DenunciasTela />);

    expect(await screen.findByText("Pessoa-0")).toBeInTheDocument();
    expect(screen.getByText("Vencida")).toBeInTheDocument();
    expect(screen.getByText("Triagem automática")).toBeInTheDocument();
    expect(screen.getAllByText("há 2 h").length).toBeGreaterThan(0);

    await userEvent.click(screen.getByRole("button", { name: "Mais antigas" }));

    expect(await screen.findByText("Nenhuma denúncia aguardando análise.")).toBeInTheDocument();
    expect(fetchFalso.mock.calls.map(([url]) => url)).toContain("/api/admin/denuncias?pagina=1");
  });
});
