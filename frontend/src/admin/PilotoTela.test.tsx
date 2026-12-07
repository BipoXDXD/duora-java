import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PilotoTela } from "./PilotoTela";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("PilotoTela", () => {
  it("abrirCadastroPedeConfirmacao", async () => {
    const usuario = userEvent.setup();
    let aberto = false;
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/piloto": () =>
        new Response(
          JSON.stringify({
            cadastroAberto: aberto,
            maximoSimultaneos: 3,
            encontrosAtivos: 1,
            aguardandoVaga: 2,
            esperaMaisLonga: new Date(Date.now() - 4 * 60_000).toISOString(),
          }),
          { status: 200, headers: { "Content-Type": "application/json" } },
        ),
      "/api/admin/piloto/cadastro": (_url, init) => {
        const bruto = typeof init?.body === "string" ? init.body : "{}";
        const corpo = JSON.parse(bruto) as { aberto: boolean };
        aberto = corpo.aberto;
        return new Response(null, { status: 204 });
      },
    });

    render(<PilotoTela />);

    expect(await screen.findByText("Fechado")).toBeInTheDocument();
    expect(screen.getByText("1")).toBeInTheDocument();
    expect(screen.getByText("2")).toBeInTheDocument();

    await usuario.click(screen.getByRole("button", { name: "Abrir cadastro" }));

    expect(screen.getByText("Abrir o cadastro para qualquer pessoa?")).toBeInTheDocument();
    expect(fetchFalso.mock.calls.some(([url]) => url === "/api/admin/piloto/cadastro")).toBe(false);

    await usuario.click(screen.getByRole("button", { name: "Confirmar" }));

    expect(await screen.findByText("Aberto")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Fechar cadastro" })).toBeInTheDocument();
    expect(fetchFalso.mock.calls.find(([url]) => url === "/api/admin/piloto/cadastro")?.[1]).toMatchObject({
      method: "PUT",
      body: JSON.stringify({ aberto: true }),
    });
  });

  it("capacidadeForaDaFaixaNaoEnvia", async () => {
    const usuario = userEvent.setup();
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/piloto": {
        corpo: {
          cadastroAberto: false,
          maximoSimultaneos: 3,
          encontrosAtivos: 0,
          aguardandoVaga: 0,
          esperaMaisLonga: null,
        },
      },
      "/api/admin/piloto/capacidade": { status: 204 },
    });

    render(<PilotoTela />);

    const campo = await screen.findByLabelText("Máximo de encontros simultâneos");
    await usuario.clear(campo);
    await usuario.type(campo, "51");
    await usuario.click(screen.getByRole("button", { name: "Salvar" }));

    expect(screen.getByRole("alert")).toHaveTextContent("A capacidade vai de 1 a 50 encontros.");
    expect(fetchFalso.mock.calls.some(([url]) => url === "/api/admin/piloto/capacidade")).toBe(false);

    await usuario.clear(campo);
    await usuario.type(campo, "5");
    await usuario.click(screen.getByRole("button", { name: "Salvar" }));

    expect(await screen.findByText("Capacidade atualizada para 5 encontros simultâneos.")).toBeInTheDocument();
    expect(fetchFalso.mock.calls.find(([url]) => url === "/api/admin/piloto/capacidade")?.[1]).toMatchObject({
      method: "PUT",
      body: JSON.stringify({ maximo: 5 }),
    });
  });

  it("recomendacaoAparecesoComValor", async () => {
    const metricasStub = (recomendacao: number | null) =>
      new Response(
        JSON.stringify({
          dias: [],
          hoje: { dia: "2026-12-06", valores: {} },
          totais: {},
          avaliacao: {
            resultado: "AMOSTRA_INSUFICIENTE",
            sugestao: "Aguardar amostra mínima",
            alertas: [],
            encontrosFaltantes: 40,
            respostasFaltantes: 30,
            semanasDecorridas: 0,
          },
          recomendacaoDeCapacidade: recomendacao,
        }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      );

    const fetchFalso = vi.fn((entrada: RequestInfo | URL) => {
      const url = typeof entrada === "string" ? entrada : "";
      if (url.startsWith("/api/admin/metricas")) {
        return Promise.resolve(metricasStub(5));
      }
      if (url === "/api/admin/piloto") {
        return Promise.resolve(
          new Response(
            JSON.stringify({
              cadastroAberto: false,
              maximoSimultaneos: 3,
              encontrosAtivos: 3,
              aguardandoVaga: 4,
              esperaMaisLonga: null,
            }),
            { status: 200, headers: { "Content-Type": "application/json" } },
          ),
        );
      }
      return Promise.resolve(new Response(JSON.stringify({ codigo: "NAO_ENCONTRADO" }), { status: 404 }));
    });
    vi.stubGlobal("fetch", fetchFalso);

    render(<PilotoTela />);

    expect(await screen.findByText(/Recomendação: subir para/i)).toHaveTextContent(
      "Recomendação: subir para 5 encontros simultâneos.",
    );
  });
});
