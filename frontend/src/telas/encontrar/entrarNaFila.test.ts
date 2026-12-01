import { afterEach, describe, expect, it, vi } from "vitest";
import type { ResultadoDePosicao } from "../../geo/obterPosicao";
import { entrarNaFilaComPosicao } from "./entrarNaFila";

const ESTADO = {
  situacao: "AGUARDANDO_COMPATIVEL",
  desde: "2026-11-28T19:00:00Z",
  posicao: null,
  estimativaMinutos: null,
  encontroId: null,
  cenario: null,
};

/** Responde o POST /api/fila e devolve os corpos enviados. */
function prepararFetch(): unknown[] {
  const corpos: unknown[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>((_entrada, opcoes) => {
      corpos.push(JSON.parse(typeof opcoes?.body === "string" ? opcoes.body : "null"));
      return Promise.resolve(
        new Response(JSON.stringify(ESTADO), { status: 200, headers: { "Content-Type": "application/json" } }),
      );
    }),
  );
  return corpos;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("entrarNaFilaComPosicao", () => {
  it("semConsentimentoNaoPedePosicao", async () => {
    const corpos = prepararFetch();
    const obter = vi.fn<() => Promise<ResultadoDePosicao>>();

    await entrarNaFilaComPosicao(false, obter);

    expect([obter.mock.calls.length, corpos]).toEqual([0, [{}]]);
  });

  it("comConsentimentoMandaACoordenadaArredondada", async () => {
    const corpos = prepararFetch();

    await entrarNaFilaComPosicao(true, () =>
      Promise.resolve({ ok: true, coordenada: { latitude: -23.55052, longitude: -46.63331 } }),
    );

    expect(corpos).toEqual([{ latitude: -23.55, longitude: -46.63 }]);
  });

  it("posicaoNegadaEntraSemCoordenadas", async () => {
    const corpos = prepararFetch();

    await entrarNaFilaComPosicao(true, () => Promise.resolve({ ok: false, falha: "negada" }));

    expect(corpos).toEqual([{}]);
  });
});
