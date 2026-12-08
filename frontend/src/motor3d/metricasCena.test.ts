import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { registrarMetricaCena } from "./metricasCena";

describe("registrarMetricaCena", () => {
  const fetchFalso = vi.fn<typeof fetch>();

  beforeEach(() => {
    fetchFalso.mockReset();
    fetchFalso.mockResolvedValue(new Response(null, { status: 204 }));
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("envia POST /api/metricas/cena com X-Duora: 1 e payload de carga", async () => {
    registrarMetricaCena({ cenario: "praia", evento: "carga", duracaoMs: 123.7 }, fetchFalso);

    await vi.waitFor(() => {
      expect(fetchFalso).toHaveBeenCalledOnce();
    });
    const [url, init] = fetchFalso.mock.calls[0] ?? [];
    expect(url).toBe("/api/metricas/cena");
    expect(init?.method).toBe("POST");
    expect(init?.headers).toMatchObject({
      "Content-Type": "application/json",
      "X-Duora": "1",
    });
    expect(JSON.parse(typeof init?.body === "string" ? init.body : "")).toEqual({
      cenario: "praia",
      evento: "carga",
      duracaoMs: 124,
    });
  });

  it("omite duracaoMs quando nao informada ou invalida", async () => {
    registrarMetricaCena({ cenario: "terraco", evento: "fallback", duracaoMs: -5 }, fetchFalso);

    await vi.waitFor(() => {
      expect(fetchFalso).toHaveBeenCalledOnce();
    });
    const corpo = fetchFalso.mock.calls[0]?.[1]?.body;
    expect(JSON.parse(typeof corpo === "string" ? corpo : "")).toEqual({
      cenario: "terraco",
      evento: "fallback",
    });
  });

  it("falha silenciosamente quando offline ou fetch lanca", async () => {
    fetchFalso.mockRejectedValue(new TypeError("offline"));

    expect(() => {
      registrarMetricaCena({ cenario: "terraco", evento: "contexto_perdido" }, fetchFalso);
    }).not.toThrow();

    await Promise.resolve();
    expect(fetchFalso).toHaveBeenCalledOnce();
  });
});
