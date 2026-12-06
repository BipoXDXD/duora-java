import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { RecursosTela } from "./RecursosTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("RecursosTela", () => {
  it("filaVaziaMostraTextoHonesto", async () => {
    stubarFetchAdmin({
      "/api/admin/recursos?pagina=0": { corpo: [] },
    });

    render(<RecursosTela />);

    expect(await screen.findByText("Nenhum recurso aguardando análise.")).toBeInTheDocument();
  });

  it("mostraTravaDe24hQuandoAindaNaoLiberado", async () => {
    const futuro = new Date(Date.now() + 3_600_000).toISOString();
    stubarFetchAdmin({
      "/api/admin/recursos?pagina=0": {
        corpo: [
          {
            id: "rec-1",
            contaId: "conta-1",
            apelido: "Bia",
            texto: "Foi um mal-entendido.",
            motivoBanimento: "ASSEDIO",
            regraTexto: "Assédio ou ofensa a outra pessoa.",
            denunciaId: "den-1",
            banidaEm: "2026-12-06T00:00:00Z",
            enviadoEm: "2026-12-06T01:00:00Z",
            liberadoParaDecisaoEm: futuro,
            prazo: "2026-12-08T01:00:00Z",
            vencida: false,
          },
        ],
      },
    });

    render(<RecursosTela />);

    expect(await screen.findByText(/Trava de 24 h ativa/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Manter banimento" })).toHaveAttribute("aria-disabled", "true");
    expect(screen.getByRole("button", { name: "Reverter banimento" })).toHaveAttribute("aria-disabled", "true");
    expect(screen.getByRole("link", { name: "Ver denúncia original" })).toHaveAttribute(
      "href",
      "/admin/denuncias/den-1",
    );
  });

  it("reverteRecursoQuandoLiberado", async () => {
    const passado = new Date(Date.now() - 3_600_000).toISOString();
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/recursos?pagina=0": {
        corpo: [
          {
            id: "rec-2",
            contaId: "conta-2",
            apelido: "Caio",
            texto: "Peço revisão da conta.",
            motivoBanimento: "OUTRO",
            regraTexto: "Violação dos termos de uso.",
            denunciaId: null,
            banidaEm: "2026-12-04T00:00:00Z",
            enviadoEm: "2026-12-04T01:00:00Z",
            liberadoParaDecisaoEm: passado,
            prazo: "2026-12-06T01:00:00Z",
            vencida: false,
          },
        ],
      },
      "/api/admin/recursos/rec-2/reverter": {
        corpo: { situacao: "REVERTIDO", contaBanida: false, contaReativada: true },
      },
    });

    render(<RecursosTela />);

    await screen.findByText("Caio");
    await userEvent.click(screen.getByRole("button", { name: "Reverter banimento" }));
    const confirmar = screen.getAllByRole("button", { name: "Reverter banimento" });
    await userEvent.click(confirmar[confirmar.length - 1] as HTMLElement);

    expect(await screen.findByText("Banimento de Caio revertido e conta reativada.")).toBeInTheDocument();
    expect(fetchFalso.mock.calls.map(([url]) => url)).toContain("/api/admin/recursos/rec-2/reverter");
  });
});
