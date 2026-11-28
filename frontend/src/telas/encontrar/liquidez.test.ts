import { describe, expect, it } from "vitest";
import { textoDaEsperaTipica, textoDasHorasDePico, textoDaVaga, textoDoTempoNaFila } from "./liquidez";

describe("liquidez", () => {
  it("horasDePicoComTextoExato", () => {
    expect(textoDasHorasDePico([19, 20, 21])).toBe("Horários com mais gente: 19h, 20h e 21h.");
  });

  it("umaHora", () => {
    expect(textoDasHorasDePico([0])).toBe("Horários com mais gente: 0h.");
  });

  it("duasHoras", () => {
    expect(textoDasHorasDePico([1, 13])).toBe("Horários com mais gente: 1h e 13h.");
  });

  it("semHorasNada", () => {
    expect(textoDasHorasDePico([])).toBeNull();
  });

  it("esperaTipica", () => {
    expect(textoDaEsperaTipica(4)).toBe("Espera típica agora: cerca de 4 min.");
  });

  it("vagaComEstimativa", () => {
    expect(textoDaVaga(3, 9)).toBe(
      "Todos os encontros estão ocupados. Você é a 3ª pessoa na fila. Tempo estimado: cerca de 9 min.",
    );
  });

  it("vagaSemEstimativa", () => {
    expect(textoDaVaga(3, null)).toBe("Todos os encontros estão ocupados. Você é a 3ª pessoa na fila.");
  });

  it("tempoNaFila", () => {
    expect([textoDoTempoNaFila(30), textoDoTempoNaFila(125)]).toEqual([
      "Na fila há menos de 1 min.",
      "Na fila há 2 min.",
    ]);
  });
});
