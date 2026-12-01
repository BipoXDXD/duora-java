import { describe, expect, it } from "vitest";
import type { EstadoNaFila } from "../../api/fila";
import { avancar, type EtapaDaFila } from "./etapasDaFila";

const ESPERANDO: EstadoNaFila = {
  situacao: "AGUARDANDO_COMPATIVEL",
  desde: "2026-11-28T19:00:00Z",
  posicao: null,
  estimativaMinutos: null,
  encontroId: null,
  cenario: null,
};

const PAREADO: EstadoNaFila = {
  ...ESPERANDO,
  situacao: "PAREADO",
  encontroId: "enc-1",
  cenario: "terraco",
};

describe("avancar", () => {
  it("pareadoDuasVezesPedeUmAssento", () => {
    const pareado = avancar({ tipo: "naFila", estado: ESPERANDO }, { tipo: "recebeuPareado", encontroId: "enc-1" });
    const abrindo = avancar(pareado, { tipo: "pediuAssento" });

    // O segundo fila.pareado não volta a pareado: ninguém pede o assento de novo.
    const depois = avancar(abrindo, { tipo: "recebeuPareado", encontroId: "enc-1" });

    expect([pareado.tipo, abrindo.tipo, avancar(depois, { tipo: "pediuAssento" })]).toEqual([
      "pareado",
      "abrindo",
      abrindo,
    ]);
  });

  it("estadoPareadoViraPareado", () => {
    expect(avancar({ tipo: "naFila", estado: ESPERANDO }, { tipo: "recebeuEstado", estado: PAREADO })).toEqual({
      tipo: "pareado",
      encontroId: "enc-1",
    });
  });

  it("assentoFalhouComFilaVoltaANaFila", () => {
    const abrindo: EtapaDaFila = { tipo: "abrindo", encontroId: "enc-1" };

    expect(avancar(abrindo, { tipo: "assentoFalhou", fila: ESPERANDO })).toEqual({ tipo: "naFila", estado: ESPERANDO });
  });

  it("saindoIgnoraEstado", () => {
    const saindo: EtapaDaFila = { tipo: "saindo", estado: ESPERANDO };

    expect(avancar(saindo, { tipo: "recebeuEstado", estado: PAREADO })).toBe(saindo);
  });

  it("pareadoParadoAceitaAVoltaParaAEspera", () => {
    // Entre tentativas do assento: o servidor desfez o par e devolveu a pessoa à espera.
    const pareado: EtapaDaFila = { tipo: "pareado", encontroId: "enc-1" };

    expect(avancar(pareado, { tipo: "recebeuEstado", estado: ESPERANDO })).toEqual({
      tipo: "naFila",
      estado: ESPERANDO,
    });
  });
});
