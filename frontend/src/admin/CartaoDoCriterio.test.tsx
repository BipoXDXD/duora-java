import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { CartaoDoCriterio } from "./CartaoDoCriterio";

describe("CartaoDoCriterio", () => {
  it("cartaoMostraAmostraFaltante", () => {
    render(
      <CartaoDoCriterio
        avaliacao={{
          resultado: "AMOSTRA_INSUFICIENTE",
          sugestao: "Aguardar amostra mínima",
          alertas: [],
          encontrosFaltantes: 12,
          respostasFaltantes: 8,
          semanasDecorridas: 2,
        }}
      />,
    );

    expect(screen.getByText("Amostra insuficiente")).toBeInTheDocument();
    expect(screen.getByText("Aguardar amostra mínima")).toBeInTheDocument();
    expect(screen.getByText("Faltam 12 encontros concluídos para avaliar.")).toBeInTheDocument();
    expect(screen.getByText("Faltam 8 respostas de feedback para avaliar.")).toBeInTheDocument();
  });

  it("exibeAlertasDeGuardaCorpoQuandoPresentes", () => {
    render(
      <CartaoDoCriterio
        avaliacao={{
          resultado: "VALIDADO",
          sugestao: "Ampliar o piloto",
          alertas: ["Denúncias confirmadas acima de 5% dos encontros", "SLA abaixo de 90%"],
          encontrosFaltantes: 0,
          respostasFaltantes: 0,
          semanasDecorridas: 4,
        }}
      />,
    );

    expect(screen.getByText("Validado")).toBeInTheDocument();
    expect(screen.getByText("Ampliar o piloto")).toBeInTheDocument();
    expect(screen.getByText("Denúncias confirmadas acima de 5% dos encontros")).toBeInTheDocument();
    expect(screen.getByText("SLA abaixo de 90%")).toBeInTheDocument();
  });
});
