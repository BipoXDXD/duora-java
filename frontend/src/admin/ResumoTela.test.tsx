import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { ResumoTela } from "./ResumoTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("ResumoTela", () => {
  it("exibeContagensIdadeMaisAntigaEVencidas", async () => {
    const tresHorasAtras = new Date(Date.now() - 3 * 3_600_000 - 10_000).toISOString();
    stubarFetchAdmin({
      "/api/admin/resumo": {
        corpo: {
          p0Pendentes: 2,
          p1Pendentes: 4,
          p2Pendentes: 7,
          fotosPendentes: 3,
          recursosPendentes: 1,
          denunciasPublicasPendentes: 5,
          casosAbertos: 1,
          vencidas: 6,
          maisAntigaPendente: tresHorasAtras,
          proximoPrazo: "2026-12-06T12:00:00Z",
        },
      },
    });

    render(<ResumoTela />);

    expect(await screen.findByText("Mais antiga há 3 h")).toBeInTheDocument();
    expect(screen.getByText("6")).toHaveClass("text-coral");
    expect(screen.getByRole("link", { name: /Denúncias P0/i })).toHaveAttribute("href", "/admin/denuncias");
    expect(screen.getByRole("link", { name: /Fotos pendentes/i })).toHaveAttribute("href", "/admin/fotos");
    expect(screen.getByRole("link", { name: /Casos abertos/i })).toHaveAttribute("href", "/admin/casos");
  });
});
