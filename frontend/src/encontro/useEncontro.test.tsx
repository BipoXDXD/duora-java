import { act, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ApiDoCenario, Resposta } from "../api/cliente";
import type { Visao } from "../dominio/visao";
import type { Canal, EstadoDaConexao } from "../eventos/canal";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { useEncontro } from "./useEncontro";

function canalControlavel(estadoInicial: EstadoDaConexao = "conectado") {
  let estado: EstadoDaConexao = estadoInicial;
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const mudancas = new Set<() => void>();
  const reconexoes = new Set<() => void>();
  const encerrar = vi.fn();

  const canal: Canal = {
    assinar: (nome, fn) => {
      const conjunto = assinantes.get(nome) ?? new Set();
      conjunto.add(fn as (dados: unknown) => void);
      assinantes.set(nome, conjunto);
      return () => {
        conjunto.delete(fn as (dados: unknown) => void);
      };
    },
    aoReconectar: (fn) => {
      reconexoes.add(fn);
      return () => {
        reconexoes.delete(fn);
      };
    },
    aoMudarEstado: (fn) => {
      mudancas.add(fn);
      return () => {
        mudancas.delete(fn);
      };
    },
    estado: () => estado,
    retomar: () => undefined,
    encerrar,
  };

  return {
    canal,
    encerrar,
    emitir: (nome: string, dados: unknown) => {
      for (const fn of assinantes.get(nome) ?? []) {
        fn(dados);
      }
    },
    mudarEstado: (novo: EstadoDaConexao) => {
      estado = novo;
      for (const fn of mudancas) {
        fn();
      }
    },
  };
}

function visaoBase(versao = 1): Visao {
  return {
    encontroId: "enc-1",
    fase: "MONTANDO",
    versao,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bia", conectado: true, fotoBorradaUrl: null },
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: null, lugaresPermitidos: ["C1"] },
      { peca: "banco", assento: "B", lugar: null },
    ],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 2 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "hash-sala",
    encontro: { id: "enc-1", terminaEm: null, avisoFinal: false, pedidoDeEncerrar: null },
    imagens: { voce: false, parceiro: false, habilitadas: false },
  };
}

function apiFalsa(resposta: Resposta): ApiDoCenario {
  return {
    obterSala: vi.fn().mockResolvedValue(resposta),
    moverPeca: vi.fn(),
    sinalizar: vi.fn(),
    marcarPronto: vi.fn(),
    pedirAjuste: vi.fn(),
    recusarAjuste: vi.fn(),
    tocarAbertura: vi.fn(),
    sair: vi.fn(),
  };
}

function Harness({
  api,
  canalEventos,
  aoNavegar,
}: {
  api: ApiDoCenario;
  canalEventos: Canal;
  aoNavegar: (caminho: string) => void;
}) {
  const { sessao, estado } = useEncontro({
    cenario: cenarioDoTerraco(),
    api,
    canalEventos,
    aoNavegar,
  });
  const versao = estado.tela === "montagem" ? estado.visao.versao : -1;
  return (
    <div>
      <span data-testid="versao">{String(versao)}</span>
      <button
        type="button"
        onClick={() => {
          void sessao.responderEncerramento(true);
        }}
      >
        Aceitar
      </button>
    </div>
  );
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("useEncontro", () => {
  it("estadoChegaPeloSse", async () => {
    const api = apiFalsa({ naoMudou: false, visao: visaoBase(1), etag: '"e1"' });
    const { canal, emitir } = canalControlavel("conectado");

    render(<Harness api={api} canalEventos={canal} aoNavegar={vi.fn()} />);
    expect(await screen.findByTestId("versao")).toHaveTextContent(/^1$/);
    expect(api.obterSala).toHaveBeenCalledTimes(1);

    act(() => {
      emitir("encontro.estado", visaoBase(2));
    });
    expect(screen.getByTestId("versao")).toHaveTextContent(/^2$/);
    expect(api.obterSala).toHaveBeenCalledTimes(1);
  });

  it("sseCaidoVoltaAoPolling", async () => {
    vi.useFakeTimers();
    const api = apiFalsa({ naoMudou: false, visao: visaoBase(1), etag: '"e1"' });
    const { canal, mudarEstado } = canalControlavel("conectado");

    render(<Harness api={api} canalEventos={canal} aoNavegar={vi.fn()} />);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(api.obterSala).toHaveBeenCalledTimes(1);

    act(() => {
      mudarEstado("reconectando");
    });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(9_500);
    });
    expect(api.obterSala).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(600);
    });
    expect(api.obterSala).toHaveBeenCalledTimes(2);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2_100);
    });
    expect(api.obterSala).toHaveBeenCalledTimes(3);

    act(() => {
      mudarEstado("conectado");
    });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(6_000);
    });
    expect(api.obterSala).toHaveBeenCalledTimes(3);
  });

  it("encerradoComDecisaoNavega", async () => {
    const api = apiFalsa({ naoMudou: false, visao: visaoBase(1), etag: '"e1"' });
    const { canal, emitir } = canalControlavel("conectado");
    const aoNavegar = vi.fn();

    render(<Harness api={api} canalEventos={canal} aoNavegar={aoNavegar} />);
    expect(await screen.findByTestId("versao")).toHaveTextContent(/^1$/);

    act(() => {
      emitir("encontro.encerrado", { encontroId: "enc-1", motivo: "ACORDO", decisao: true });
    });
    expect(aoNavegar).toHaveBeenCalledWith("/encontros/enc-1/decisao?par=Bia");

    act(() => {
      emitir("encontro.encerrado", { encontroId: "enc-1", motivo: "DENUNCIA", decisao: false });
    });
    expect(aoNavegar).toHaveBeenCalledWith("/encontrar?aviso=denuncia");
  });

  it("aguardandoParMantemPollingAteMontagem", async () => {
    vi.useFakeTimers();
    const esperando: Visao = { ...visaoBase(0), fase: "AGUARDANDO_PAR", parceiro: null };
    const entrando: Visao = visaoBase(1);
    const obterSala = vi
      .fn<ApiDoCenario["obterSala"]>()
      .mockResolvedValueOnce({ naoMudou: false, visao: esperando, etag: '"e0"' })
      .mockResolvedValueOnce({ naoMudou: false, visao: entrando, etag: '"e1"' });
    const api: ApiDoCenario = {
      ...apiFalsa({ naoMudou: false, visao: esperando, etag: '"e0"' }),
      obterSala,
    };
    const { canal } = canalControlavel("conectado");

    render(<Harness api={api} canalEventos={canal} aoNavegar={vi.fn()} />);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(obterSala).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_050);
    });
    expect(obterSala).toHaveBeenCalledTimes(2);
    expect(screen.getByTestId("versao")).toHaveTextContent(/^1$/);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(6_000);
    });
    expect(obterSala).toHaveBeenCalledTimes(2);
  });

  it("responderEncerramentoMantemApelidoDoParNaNavegacao", async () => {
    const responderEncerramento = vi.fn().mockResolvedValue({ naoMudou: true, visao: null, etag: null });
    const api: ApiDoCenario = {
      ...apiFalsa({ naoMudou: false, visao: visaoBase(1), etag: '"e1"' }),
      responderEncerramento,
    };
    const { canal, emitir } = canalControlavel("conectado");
    const aoNavegar = vi.fn();

    render(<Harness api={api} canalEventos={canal} aoNavegar={aoNavegar} />);
    expect(await screen.findByTestId("versao")).toHaveTextContent(/^1$/);

    await act(async () => {
      screen.getByRole("button", { name: "Aceitar" }).click();
      await Promise.resolve();
    });
    act(() => {
      emitir("encontro.encerrado", { encontroId: "enc-1", motivo: "ACORDO", decisao: true });
    });
    expect(aoNavegar).toHaveBeenCalledWith("/encontros/enc-1/decisao?par=Bia");
  });

  it("eventoModeracaoContaFechaCanalENavegaParaContaIndisponivel", async () => {
    const api = apiFalsa({ naoMudou: false, visao: visaoBase(1), etag: '"e1"' });
    const { canal, emitir, encerrar } = canalControlavel("conectado");
    const aoNavegar = vi.fn();
    sessionStorage.clear();

    render(<Harness api={api} canalEventos={canal} aoNavegar={aoNavegar} />);
    expect(await screen.findByTestId("versao")).toHaveTextContent(/^1$/);

    act(() => {
      emitir("moderacao.conta", { situacao: "SUSPENSA" });
    });

    expect(encerrar).toHaveBeenCalledOnce();
    expect(aoNavegar).toHaveBeenCalledWith("/conta/indisponivel");
    expect(sessionStorage.getItem("duora:conta-indisponivel")).toBe(JSON.stringify({ situacao: "SUSPENSA" }));
    sessionStorage.clear();
  });
});
