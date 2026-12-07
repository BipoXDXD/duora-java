import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MetricasTela } from "./MetricasTela";
import { limparStubsAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

function respostaMetricas({
  totais = {},
  dias = [],
  hoje = { dia: "2026-12-06", valores: {} },
}: {
  totais?: Record<string, number>;
  dias?: Array<{ dia: string; valores: Record<string, number> }>;
  hoje?: { dia: string; valores: Record<string, number> };
} = {}) {
  return {
    dias,
    hoje,
    totais,
    avaliacao: {
      resultado: "AMOSTRA_INSUFICIENTE",
      sugestao: "Aguardar amostra mínima",
      alertas: [],
      encontrosFaltantes: 12,
      respostasFaltantes: 10,
      semanasDecorridas: 1,
    },
    recomendacaoDeCapacidade: null,
  };
}

describe("MetricasTela", () => {
  it("taxaComDenominadorZeroMostraTraco", async () => {
    const fetchFalso = vi.fn(() =>
      Promise.resolve(
        new Response(
          JSON.stringify(
            respostaMetricas({
              totais: {
                encontros_concluidos: 0,
                feedback_sim: 0,
                feedback_talvez: 0,
                feedback_nao: 0,
                retornaram_14d: 0,
                estreantes: 0,
                sim_mutuo: 0,
                decisoes_completas: 0,
                conversas_iniciadas: 0,
                denuncias_no_prazo: 0,
                denuncias_resolvidas: 0,
              },
            }),
          ),
          { status: 200, headers: { "Content-Type": "application/json" } },
        ),
      ),
    );
    vi.stubGlobal("fetch", fetchFalso);

    render(<MetricasTela />);

    expect(await screen.findByText("Amostra insuficiente")).toBeInTheDocument();
    const tabela = screen.getByRole("table");
    const tracos = within(tabela).getAllByText("—");
    expect(tracos.length).toBeGreaterThanOrEqual(2);
  });

  it("alternaPeriodosEBuscaNovoIntervalo", async () => {
    const usuario = userEvent.setup();
    const urls: string[] = [];
    const fetchFalso = vi.fn((entrada: RequestInfo | URL) => {
      urls.push(typeof entrada === "string" ? entrada : "");
      return Promise.resolve(
        new Response(
          JSON.stringify(
            respostaMetricas({
              dias: [{ dia: "2026-12-05", valores: { encontros_concluidos: 4, contas_novas: 2 } }],
              hoje: { dia: "2026-12-06", valores: { encontros_concluidos: 3, contas_novas: 1 } },
              totais: { encontros_concluidos: 7, contas_novas: 3 },
            }),
          ),
          { status: 200, headers: { "Content-Type": "application/json" } },
        ),
      );
    });
    vi.stubGlobal("fetch", fetchFalso);

    render(<MetricasTela />);

    expect(await screen.findByRole("button", { name: "7 dias" })).toHaveAttribute("aria-pressed", "true");
    await usuario.click(screen.getByRole("button", { name: "14 dias" }));
    expect(await screen.findByRole("button", { name: "14 dias" })).toHaveAttribute("aria-pressed", "true");
    await usuario.click(screen.getByRole("button", { name: "30 dias" }));
    expect(await screen.findByRole("button", { name: "30 dias" })).toHaveAttribute("aria-pressed", "true");

    expect(urls.length).toBeGreaterThanOrEqual(3);
  });
});
