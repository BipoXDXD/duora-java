import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";
import { CasoTela } from "./CasoTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("CasoTela", () => {
  it("apagarMaterialSoDepoisDoReporteEImagemOcultaAteVerImagem", async () => {
    let reportado = false;
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/casos/caso-1": () =>
        new Response(
          JSON.stringify({
            id: "caso-1",
            imagemId: "img-1",
            origem: "DENUNCIA",
            contaSuspeita: "conta-1",
            denunciaId: "den-1",
            protocolo: reportado ? "PF-2026-123" : null,
            reportadoEm: reportado ? "2026-12-06T02:00:00Z" : null,
            materialApagadoEm: null,
            criadoEm: "2026-12-06T00:00:00Z",
          }),
          { status: 200, headers: { "Content-Type": "application/json" } },
        ),
      "/api/admin/casos/caso-1/reporte": () => {
        reportado = true;
        return new Response(JSON.stringify({ situacao: "REPORTADO", contaBanida: false, contaReativada: false }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      },
      "/api/admin/casos/caso-1/apagar-material": {
        corpo: { situacao: "APAGADO", contaBanida: false, contaReativada: false },
      },
    });

    render(<CasoTela id="caso-1" />);

    expect(
      await screen.findByText(
        "Faça o reporte pela Denúncia Online da Polícia Federal ou pela SaferNet e registre aqui o protocolo.",
      ),
    ).toBeInTheDocument();

    expect(screen.getByRole("link", { name: "Denúncia Online da Polícia Federal" })).toHaveAttribute(
      "href",
      "https://servicos.dpf.gov.br/ferramentas/mobile/denuncia.html",
    );

    expect(screen.queryByRole("img")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Apagar material" })).toBeDisabled();

    await userEvent.click(screen.getByRole("button", { name: "Ver imagem" }));
    expect(screen.getByRole("img")).toHaveAttribute("src", "/api/admin/casos/caso-1/imagem");

    await userEvent.type(screen.getByLabelText("Protocolo da denúncia"), "PF-2026-123");
    await userEvent.click(screen.getByRole("button", { name: "Registrar reporte" }));

    await userEvent.click(screen.getByRole("button", { name: "Apagar material" }));
    const botoesApagar = screen.getAllByRole("button", { name: "Apagar material" });
    await userEvent.click(botoesApagar[botoesApagar.length - 1] as HTMLElement);

    expect(await screen.findByText("Material preservado apagado permanentemente.")).toBeInTheDocument();
    expect(fetchFalso.mock.calls.map(([url]) => url)).toContain("/api/admin/casos/caso-1/apagar-material");
  });
});
