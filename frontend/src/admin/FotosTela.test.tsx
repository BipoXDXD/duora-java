import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { FotosTela } from "./FotosTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("FotosTela", () => {
  it("filaVaziaMostraTextoHonesto", async () => {
    stubarFetchAdmin({
      "/api/admin/fotos?pagina=0": { corpo: [] },
    });

    render(<FotosTela />);

    expect(await screen.findByText("Nenhuma foto aguardando análise.")).toBeInTheDocument();
  });

  it("aprovaERecusaEBanirComCabecalhoDeOrigem", async () => {
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/fotos?pagina=0": {
        corpo: [
          {
            id: "foto-1",
            contaId: "conta-1",
            apelido: "Nina",
            enviadaEm: "2026-12-06T00:00:00Z",
            prazo: "2026-12-06T12:00:00Z",
            vencida: false,
          },
          {
            id: "foto-2",
            contaId: "conta-2",
            apelido: "Leo",
            enviadaEm: "2026-12-06T01:00:00Z",
            prazo: "2026-12-06T13:00:00Z",
            vencida: true,
          },
        ],
      },
      "/api/admin/fotos/foto-1/aprovar": {
        corpo: { situacao: "APROVADA", contaBanida: false, contaReativada: false },
      },
      "/api/admin/fotos/foto-2/recusar-e-banir": {
        corpo: { situacao: "RECUSADA", contaBanida: true, contaReativada: false },
      },
    });

    render(<FotosTela />);

    expect(await screen.findByText("Nina")).toBeInTheDocument();
    expect(screen.getByAltText("Foto enviada por Nina")).toHaveAttribute("src", "/api/admin/fotos/foto-1/nitida");
    expect(screen.getByText("Vencida")).toBeInTheDocument();

    const botoesAprovar = screen.getAllByRole("button", { name: "Aprovar" });
    await userEvent.click(botoesAprovar[0] as HTMLElement);
    expect(await screen.findByText("Foto de Nina aprovada.")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Recusar e banir" }));
    const confirmar = screen.getAllByRole("button", { name: "Recusar e banir" });
    await userEvent.click(confirmar[confirmar.length - 1] as HTMLElement);

    expect(await screen.findByText("Foto recusada e conta de Leo banida.")).toBeInTheDocument();
    const postBanir = fetchFalso.mock.calls.find(([url]) => url === "/api/admin/fotos/foto-2/recusar-e-banir");
    expect(postBanir?.[1]).toMatchObject({
      method: "POST",
      headers: expect.objectContaining({ "X-Duora-Origem": "1" }) as Record<string, string>,
    });
  });
});
