import { afterEach, describe, expect, it, vi } from "vitest";
import { conferirEncontro, criarConvite, entrarPorConvite, obterCenariosDoConvite, pedirAssento } from "./encontros";

function responder(status: number, corpo?: unknown) {
  const fetchFalso = vi.fn<typeof fetch>(() => {
    const json = corpo === undefined ? null : JSON.stringify(corpo);
    const tipo: Record<string, string> = json === null ? {} : { "Content-Type": "application/json" };
    return Promise.resolve(new Response(json, { status, headers: tipo }));
  });
  vi.stubGlobal("fetch", fetchFalso);
  return fetchFalso;
}

function chamada(fetchFalso: ReturnType<typeof responder>) {
  const [url, init] = fetchFalso.mock.calls[0] ?? [];
  return { url, metodo: init?.method, corpo: init?.body, cabecalhos: new Headers(init?.headers) };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("criarConvite", () => {
  it("criarSemCenarioMandaNull", async () => {
    const fetchFalso = responder(201, { encontroId: "enc-1", convite: "tok-1", cenario: "terraco" });

    await criarConvite(null, "chave-0001");

    const { url, metodo, corpo, cabecalhos } = chamada(fetchFalso);
    expect(url).toBe("/api/encontros/privados");
    expect(metodo).toBe("POST");
    expect(JSON.parse(corpo as string)).toEqual({ cenario: null });
    expect(cabecalhos.get("Idempotency-Key")).toBe("chave-0001");
  });

  it("criarDevolveEncontroConviteECenario", async () => {
    responder(201, { encontroId: "enc-1", convite: "tok-1", cenario: "terraco" });

    const convite = await criarConvite("terraco", "chave-0001");

    expect(convite).toEqual({ encontroId: "enc-1", convite: "tok-1", cenario: "terraco" });
  });
});

describe("entrarPorConvite", () => {
  it("entrarMandaIdempotencyKey", async () => {
    const fetchFalso = responder(200, { encontroId: "enc-1", cenario: "terraco" });

    await entrarPorConvite("tok-1", "chave-0002");

    const { url, metodo, corpo, cabecalhos } = chamada(fetchFalso);
    expect(url).toBe("/api/encontros/privados/entrar");
    expect(metodo).toBe("POST");
    expect(JSON.parse(corpo as string)).toEqual({ convite: "tok-1" });
    expect(cabecalhos.get("Idempotency-Key")).toBe("chave-0002");
  });

  it("entrarDevolveEncontroECenario", async () => {
    responder(200, { encontroId: "enc-1", cenario: "terraco" });

    const encontro = await entrarPorConvite("tok-1", "chave-0002");

    expect(encontro).toEqual({ encontroId: "enc-1", cenario: "terraco" });
  });
});

describe("pedirAssento", () => {
  it("pedirAssentoUsaOId", async () => {
    const fetchFalso = responder(200, { qualquer: "visao" });

    await pedirAssento("abc");

    expect(chamada(fetchFalso)).toMatchObject({ url: "/api/encontros/abc/assento", metodo: "POST" });
  });

  it("pedirAssentoDesisteDepoisDe10s", async () => {
    const prazo = new AbortController();
    const timeout = vi.spyOn(AbortSignal, "timeout").mockReturnValue(prazo.signal);
    vi.stubGlobal(
      "fetch",
      vi.fn<typeof fetch>(
        (_url, init) =>
          new Promise((_resolver, rejeitar) => {
            init?.signal?.addEventListener("abort", () => {
              rejeitar(new DOMException("prazo", "TimeoutError"));
            });
          }),
      ),
    );

    const pedido = pedirAssento("abc");
    prazo.abort();

    await expect(pedido).rejects.toMatchObject({ status: 0, codigo: "REDE" });
    expect(timeout).toHaveBeenCalledWith(10_000);
    timeout.mockRestore();
  });
});

describe("obterCenariosDoConvite", () => {
  it("cenariosLeAListaComIdENome", async () => {
    const fetchFalso = responder(200, { cenarios: [{ id: "terraco", nome: "Terraço" }] });

    const cenarios = await obterCenariosDoConvite();

    expect(cenarios).toEqual([{ id: "terraco", nome: "Terraço" }]);
    expect(chamada(fetchFalso)).toMatchObject({ url: "/api/encontros/privados/cenarios", metodo: "GET" });
  });
});

describe("conferirEncontro", () => {
  it("confere a conta no GET sem emitir pedido de assento", async () => {
    const fetch = responder(200, { encontroId: "enc-1" });
    await conferirEncontro("enc-1");
    expect(chamada(fetch)).toMatchObject({ url: "/api/encontro", metodo: "GET", corpo: undefined });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it.each([
    { status: 204, corpo: undefined },
    { status: 200, corpo: { encontroId: "outro-encontro" } },
  ])("sem o par correspondente não abre encontro alheio: $status", async ({ status, corpo }) => {
    const fetch = responder(status, corpo);
    await expect(conferirEncontro("enc-1")).rejects.toMatchObject({ status: 404, codigo: "FORA_DE_ENCONTRO" });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it("401 é preservado para interromper a fila", async () => {
    responder(401, { codigo: "SEM_SESSAO" });
    await expect(conferirEncontro("enc-1")).rejects.toMatchObject({ status: 401, codigo: "SEM_SESSAO" });
  });
});
