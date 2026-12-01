import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { acompanharNavegacao } from "../../rotas/navegacaoNoDocumento";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { EstadoNaFila, Movimento } from "../../api/fila";
import type { Canal, EstadoDaConexao } from "../../eventos/canal";
import { ativarAvisos } from "../../notificacao/avisos";
import type { DadosDaFila } from "../../rotas/rotas";
import { Fila } from "./Fila";

vi.mock("../../notificacao/avisos", () => ({ ativarAvisos: vi.fn(), situacaoDosAvisos: vi.fn() }));

const AGORA = new Date("2026-11-28T19:02:05Z");

const ESPERANDO: EstadoNaFila = {
  situacao: "AGUARDANDO_COMPATIVEL",
  desde: "2026-11-28T19:00:00Z",
  posicao: null,
  estimativaMinutos: null,
  encontroId: null,
  cenario: null,
};

const PAREADO: EstadoNaFila = { ...ESPERANDO, situacao: "PAREADO", encontroId: "enc-1", cenario: "terraco" };

const SEM_MOVIMENTO: Movimento = { esperaTipicaMinutos: null, horasDePico: [] };

/** Um Canal em memória: o teste emite eventos, reconecta e muda o estado da conexão. */
function canalFalso() {
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const aoReconectar = new Set<() => void>();
  const aoMudar = new Set<() => void>();
  let atual: EstadoDaConexao = "conectado";
  const retomar = vi.fn();
  function registrar<F>(conjunto: Set<F>, fn: F): () => void {
    conjunto.add(fn);
    return () => {
      conjunto.delete(fn);
    };
  }
  const canal: Canal = {
    // O vi.fn afrouxa o tipo genérico do assinar, como no teste do useEvento.
    assinar: vi.fn((nome: string, fn: (dados: unknown) => void) => {
      const doNome = assinantes.get(nome) ?? new Set();
      assinantes.set(nome, doNome);
      return registrar(doNome, fn);
    }),
    aoReconectar: (fn) => registrar(aoReconectar, fn),
    aoMudarEstado: (fn) => registrar(aoMudar, fn),
    estado: () => atual,
    retomar,
  };
  return {
    canal,
    retomar,
    emitir: (nome: string, dados: unknown) => {
      act(() => {
        for (const fn of assinantes.get(nome) ?? []) {
          fn(dados);
        }
      });
    },
    reconectar: () => {
      act(() => {
        for (const fn of aoReconectar) {
          fn();
        }
      });
    },
    mudar: (estado: EstadoDaConexao) => {
      act(() => {
        atual = estado;
        for (const fn of aoMudar) {
          fn();
        }
      });
    },
  };
}

function json(status: number, corpo?: unknown): Response {
  return corpo === undefined
    ? new Response(null, { status })
    : new Response(JSON.stringify(corpo), { status, headers: { "Content-Type": "application/json" } });
}

type Respostas = Record<string, (opcoes?: RequestInit) => Promise<Response>>;

/** Troca o fetch: cada "MÉTODO /api/..." recebe a sua resposta; o resto rejeita. Devolve o espião. */
function prepararFetch(respostas: Respostas = {}) {
  const espiao = vi.fn<typeof fetch>((entrada, opcoes) => {
    const chave = `${opcoes?.method ?? "GET"} ${typeof entrada === "string" ? entrada : ""}`;
    const resposta = respostas[chave];
    return resposta === undefined ? Promise.reject(new Error(`pedido inesperado: ${chave}`)) : resposta(opcoes);
  });
  vi.stubGlobal("fetch", espiao);
  return espiao;
}

function pedidos(espiao: ReturnType<typeof prepararFetch>): string[] {
  return espiao.mock.calls.map(
    ([entrada, opcoes]) => `${opcoes?.method ?? "GET"} ${typeof entrada === "string" ? entrada : ""}`,
  );
}

/** location.assign não aceita espião (propriedade não configurável); o global, sim. */
function espiarLocation() {
  const assign = vi.fn();
  vi.stubGlobal("location", { href: window.location.href, assign });
  return assign;
}

interface Cenario {
  fila?: EstadoNaFila | null;
  movimento?: Movimento | null;
  avisosAtivos?: boolean;
  pushDesligado?: boolean;
  loginPendente?: Promise<void>;
  ativarAvisos?: () => ReactNode;
  /** Chegou por navegação na casca (não pela primeira carga). */
  chegouNavegando?: boolean;
}

function renderizar({
  fila = ESPERANDO,
  movimento = SEM_MOVIMENTO,
  avisosAtivos = false,
  pushDesligado = false,
  loginPendente,
  ativarAvisos,
  chegouNavegando = false,
}: Cenario = {}) {
  const falso = canalFalso();
  const dados: DadosDaFila = { fila, movimento, localizacao: { consentida: false, atualizadaEm: null } };
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const roteador = createMemoryRouter(
    [
      {
        id: "fila",
        path: "/encontrar/fila",
        loader: () => dados,
        element: (
          <Fila
            canal={falso.canal}
            lerSituacaoDosAvisos={() =>
              Promise.resolve(pushDesligado ? "desligados" : avisosAtivos ? "ativos" : "inativos")
            }
            {...(ativarAvisos === undefined ? {} : { ativarAvisos })}
          />
        ),
      },
      { path: "/encontrar", element: <h1>Tela de encontrar</h1> },
      { path: "/entrar", loader: () => loginPendente ?? null, element: <h1>Tela de entrar</h1> },
    ],
    {
      initialEntries: [chegouNavegando ? "/encontrar" : "/encontrar/fila"],
      hydrationData: { loaderData: { fila: dados } },
    },
  );
  acompanharNavegacao(roteador);
  render(
    <QueryClientProvider client={cliente}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
  // A chegada por navegação: o teste aguarda antes de conferir o foco.
  const chegada = chegouNavegando ? act(() => roteador.navigate("/encontrar/fila")) : Promise.resolve();
  return { ...falso, chegada, cliente };
}

function status(): HTMLElement {
  return screen.getByRole("status", { name: "Estado da fila" });
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("Fila", () => {
  it("chegadaPorNavegacaoLevaOFocoAoTitulo", async () => {
    prepararFetch();
    await renderizar({ chegouNavegando: true, ativarAvisos: () => null }).chegada;

    expect(await screen.findByRole("heading", { level: 1, name: "Na fila" })).toHaveFocus();
  });

  it("estadoVazioComAvisosMostraTextoHonesto", async () => {
    prepararFetch();
    renderizar({ avisosAtivos: true });

    expect(
      await within(status()).findByText(
        "Ninguém compatível agora. Se você sair, avisamos quando alguém compatível estiver esperando.",
      ),
    ).toBeInTheDocument();
    expect(within(status()).getByText("No máximo um aviso por dia, nunca entre 22h e 8h.")).toBeInTheDocument();
  });

  it("estadoVazioSemAvisosOfereceAtivar", async () => {
    prepararFetch();
    renderizar({ ativarAvisos: () => <button type="button">Ativar avisos</button> });

    expect(
      await within(status()).findByText("Ninguém compatível agora. Fique nesta tela ou ative os avisos."),
    ).toBeVisible();
    expect(screen.getByRole("button", { name: "Ativar avisos" })).toBeInTheDocument();
  });

  it("ativarTrocaOTextoDoVazio", async () => {
    prepararFetch();
    vi.mocked(ativarAvisos).mockResolvedValue("ativado");
    renderizar();

    await userEvent.click(await screen.findByRole("button", { name: "Ativar avisos" }));

    expect(
      await within(status()).findByText(
        "Ninguém compatível agora. Se você sair, avisamos quando alguém compatível estiver esperando.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Ativar avisos" })).not.toBeInTheDocument();
    // O botão saiu de cena com o foco: ele vai para o título.
    expect(screen.getByRole("heading", { level: 1, name: "Na fila" })).toHaveFocus();
  });

  it("capacidadeCheiaMostraPosicaoEEstimativa", () => {
    prepararFetch();
    renderizar({ fila: { ...ESPERANDO, situacao: "AGUARDANDO_VAGA", posicao: 3, estimativaMinutos: 9 } });

    expect(status()).toHaveTextContent(
      "Todos os encontros estão ocupados. Você é a 3ª pessoa na fila. Tempo estimado: cerca de 9 min.",
    );
  });

  it("pareadoPedeAssentoENavega", async () => {
    const espiao = prepararFetch({ "POST /api/encontros/enc-1/assento": () => Promise.resolve(json(200, {})) });
    const assign = espiarLocation();
    const falso = renderizar();

    falso.emitir("fila.pareado", { encontroId: "enc-1", cenario: "terraco" });

    await vi.waitFor(() => {
      expect(assign).toHaveBeenCalledWith("/");
    });
    expect([pedidos(espiao), status().textContent]).toEqual([
      ["POST /api/encontros/enc-1/assento"],
      "Encontramos alguém. Abrindo o encontro…",
    ]);
  });

  it("pareadoChegaPeloGetDepoisDaReconexao", async () => {
    // O fila.pareado se perdeu na queda: só o GET da reconexão traz o par.
    const espiao = prepararFetch({
      "GET /api/fila": () => Promise.resolve(json(200, PAREADO)),
      "POST /api/encontros/enc-1/assento": () => Promise.resolve(json(200, {})),
    });
    const assign = espiarLocation();
    const falso = renderizar();

    falso.reconectar();

    await vi.waitFor(() => {
      expect(assign).toHaveBeenCalledWith("/");
    });
    expect(pedidos(espiao)).toEqual(["GET /api/fila", "POST /api/encontros/enc-1/assento"]);
  });

  it("assentoPerdidoForaDaFilaExplica", async () => {
    prepararFetch({
      "POST /api/encontros/enc-1/assento": () =>
        Promise.resolve(json(404, { codigo: "ENCONTRO_INEXISTENTE", mensagem: "Este encontro não existe mais." })),
      "GET /api/fila": () => Promise.resolve(json(404, { codigo: "FORA_DA_FILA", mensagem: "Você não está na fila." })),
    });
    espiarLocation();
    renderizar({ fila: PAREADO });

    expect(
      await within(status()).findByText("O encontro não começou a tempo e você saiu da fila."),
    ).toBeInTheDocument();
    expect(screen.getByText("Você não está mais na fila.")).toHaveFocus();
    expect(screen.getByRole("button", { name: "Entrar na fila de novo" })).toBeInTheDocument();
  });

  it("sairChamaDeleteEVolta", async () => {
    const espiao = prepararFetch({ "DELETE /api/fila": () => Promise.resolve(json(204)) });
    renderizar();

    await userEvent.click(screen.getByRole("button", { name: "Sair da fila" }));

    expect(await screen.findByRole("heading", { name: "Tela de encontrar" })).toBeInTheDocument();
    expect(pedidos(espiao)).toEqual(["DELETE /api/fila"]);
  });

  it("reconexaoRefazOEstado", async () => {
    prepararFetch({
      "GET /api/fila": () =>
        Promise.resolve(json(200, { ...ESPERANDO, situacao: "AGUARDANDO_VAGA", posicao: 2, estimativaMinutos: null })),
    });
    const falso = renderizar();

    falso.reconectar();

    await vi.waitFor(() => {
      expect(status()).toHaveTextContent("Todos os encontros estão ocupados. Você é a 2ª pessoa na fila.");
    });
  });

  it("reconectandoSoAvisaDepoisDe3s", () => {
    vi.useFakeTimers();
    prepararFetch();
    const falso = renderizar();
    falso.mudar("reconectando");

    act(() => {
      vi.advanceTimersByTime(2_999);
    });
    const antes = screen.queryByText("Conexão instável. Tentando reconectar…");
    act(() => {
      vi.advanceTimersByTime(1);
    });

    expect([antes, screen.queryByText("Conexão instável. Tentando reconectar…")]).toEqual([
      null,
      expect.any(HTMLElement),
    ]);
  });

  it("substituidoOfereceUsarEstaAba", async () => {
    prepararFetch();
    const falso = renderizar();
    falso.mudar("substituido");

    expect(screen.getByText("A fila está aberta em outra aba.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Usar esta aba" }));

    expect(falso.retomar).toHaveBeenCalledTimes(1);
  });

  it.each([
    [4, ["Espera típica agora: cerca de 4 min."]],
    [null, []],
  ])("esperaTipicaSoComDado (%s)", (esperaTipicaMinutos, esperado) => {
    prepararFetch();
    renderizar({ movimento: { esperaTipicaMinutos, horasDePico: [] } });

    expect(screen.queryAllByText(/^Espera típica/).map((p) => p.textContent)).toEqual(esperado);
  });

  it("cronometroForaDoStatus", () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(AGORA);
    prepararFetch();
    renderizar();

    const cronometro = screen.getByText("Na fila há 2 min.");

    expect(status()).not.toContainElement(cronometro);
  });

  it("assentoQueFalhaSempreParaNoPrazoDeEntrada", async () => {
    vi.useFakeTimers();
    vi.spyOn(Math, "random").mockReturnValue(1);
    // O servidor segue dizendo PAREADO, mas o assento nunca sai.
    const espiao = prepararFetch({
      "POST /api/encontros/enc-1/assento": () => Promise.resolve(json(503, { codigo: "X", mensagem: "x" })),
      "GET /api/fila": () => Promise.resolve(json(200, PAREADO)),
    });
    espiarLocation();
    renderizar({ fila: PAREADO });

    await avancarSegundos(60);
    const noPrazo = assentosPedidos(espiao);
    await avancarSegundos(240);

    expect([noPrazo <= 6, assentosPedidos(espiao)]).toEqual([true, noPrazo]);
  });

  it("assentoSemRespostaTentaDeNovoComOCanalEstavel", async () => {
    vi.useFakeTimers();
    const semRede = () => Promise.reject(new TypeError("Failed to fetch"));
    const espiao = prepararFetch({ "POST /api/encontros/enc-1/assento": semRede, "GET /api/fila": semRede });
    espiarLocation();
    renderizar({ fila: PAREADO });

    await avancarSegundos(5);

    expect(assentosPedidos(espiao)).toBeGreaterThan(1);
  });

  it("reconexaoNoMeioDaEsperaNaoDobraAsTentativas", async () => {
    vi.useFakeTimers();
    vi.spyOn(Math, "random").mockReturnValue(1);
    const semRede = () => Promise.reject(new TypeError("Failed to fetch"));
    const espiao = prepararFetch({ "POST /api/encontros/enc-1/assento": semRede, "GET /api/fila": semRede });
    espiarLocation();
    const falso = renderizar({ fila: PAREADO });
    await avancarSegundos(1);

    falso.reconectar();
    await avancarSegundos(3);

    // 1ª no início, 2ª na reconexão; a espera de 2 s da 1ª foi trocada pela de 4 s da 2ª.
    expect(assentosPedidos(espiao)).toBe(2);
  });
});

function assentosPedidos(espiao: ReturnType<typeof prepararFetch>): number {
  return pedidos(espiao).filter((p) => p.startsWith("POST /api/encontros/")).length;
}

/** Anda o relógio falso de segundo em segundo, deixando as promessas de cada passo resolverem. */
async function avancarSegundos(segundos: number) {
  for (let i = 0; i < segundos; i++) {
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_000);
    });
  }
}

describe("recuperação da fila", () => {
  it("pushDesligadoNaoConvidaAAtivar", async () => {
    prepararFetch();
    renderizar({ pushDesligado: true });
    expect(
      await within(status()).findByText("Ninguém compatível agora. Fique nesta tela para encontrar alguém."),
    ).toBeVisible();
    expect(screen.queryByRole("button", { name: "Ativar avisos" })).not.toBeInTheDocument();
  });
  it("sessaoExpiradaDuranteAQuedaLimpaCacheEVaiAoLogin", async () => {
    vi.useFakeTimers();
    prepararFetch({ "GET /api/fila": () => Promise.resolve(json(401, { codigo: "SESSAO_EXPIRADA" })) });
    const { mudar, cliente } = renderizar();
    cliente.setQueryData(["conta"], { estado: "ATIVA" });
    cliente.setQueryData(["perfil"], { apelido: "Lua" });
    mudar("reconectando");
    await act(() => vi.advanceTimersByTimeAsync(3_000));
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
    expect(cliente.getQueryData(["conta"])).toBeUndefined();
    expect(cliente.getQueryData(["perfil"])).toBeUndefined();
  });
  it("falhaTransitoriaDuranteAQuedaPermiteRecuperar", async () => {
    vi.useFakeTimers();
    const fetch = prepararFetch({ "GET /api/fila": () => Promise.resolve(json(503)) });
    const { mudar } = renderizar();
    mudar("reconectando");
    await act(() => vi.advanceTimersByTimeAsync(3_000));
    expect(screen.getByText("Conexão instável. Tentando reconectar…")).toBeVisible();
    expect(pedidos(fetch)).toContain("GET /api/fila");
    expect(screen.queryByRole("heading", { name: "Tela de entrar" })).not.toBeInTheDocument();
  });
});

it("respostaAntigaDaFilaNaoRepoeCacheDepoisDaSessaoExpirar", async () => {
  vi.useFakeTimers();
  let responderPrimeira: (r: Response) => void = () => undefined;
  const primeira = new Promise<Response>((resolver) => {
    responderPrimeira = resolver;
  });
  let concluirLogin: () => void = () => undefined;
  const loginPendente = new Promise<void>((resolver) => {
    concluirLogin = resolver;
  });
  let pedidosDaFila = 0;
  prepararFetch({
    "GET /api/fila": () => {
      pedidosDaFila++;
      return pedidosDaFila === 1 ? primeira : Promise.resolve(json(401, { codigo: "SESSAO_EXPIRADA" }));
    },
  });
  const { mudar, reconectar, emitir, cliente } = renderizar({ loginPendente });
  mudar("reconectando");
  await act(() => vi.advanceTimersByTimeAsync(3_000));
  reconectar();
  await act(() => vi.advanceTimersByTimeAsync(0));
  emitir("fila.estado", ESPERANDO);
  expect(cliente.getQueryData(["fila"])).toBeUndefined();
  responderPrimeira(json(200, ESPERANDO));
  await act(() => vi.advanceTimersByTimeAsync(0));
  expect(cliente.getQueryData(["fila"])).toBeUndefined();
  concluirLogin();
  await act(() => vi.advanceTimersByTimeAsync(0));
  expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
});

/** O servidor ou a rede só responde quando o teste libera a continuação. */
function adiada<T>() {
  let resolver: (valor: T) => void = () => undefined;
  let rejeitar: (erro: Error) => void = () => undefined;
  const promessa = new Promise<T>((resolve, reject) => {
    resolver = resolve;
    rejeitar = reject;
  });
  return { promessa, resolver, rejeitar };
}

/** Usa o relógio controlado para disparar o mesmo AbortSignal usado pelo fetch real. */
function prazosControlados() {
  vi.spyOn(AbortSignal, "timeout").mockImplementation((ms) => {
    const prazo = new AbortController();
    setTimeout(() => {
      prazo.abort(new DOMException("prazo", "TimeoutError"));
    }, ms);
    return prazo.signal;
  });
}

function ateCancelar(opcoes?: RequestInit): Promise<Response> {
  return new Promise((_resolve, reject) => {
    opcoes?.signal?.addEventListener("abort", () => {
      reject(new DOMException("prazo", "TimeoutError"));
    });
  });
}

describe("recuperação limitada do assento", () => {
  it.each(["abre", "sai"] as const)("postExpiraEGetPenduradoPermiteNovaTentativaQue %s", async (destino) => {
    vi.useFakeTimers();
    vi.spyOn(Math, "random").mockReturnValue(1);
    prazosControlados();
    let assentos = 0;
    let leituras = 0;
    const espiao = prepararFetch({
      "POST /api/encontros/enc-1/assento": (opcoes) => {
        assentos++;
        return assentos === 1 ? ateCancelar(opcoes) : Promise.resolve(json(destino === "abre" ? 200 : 503));
      },
      "GET /api/fila": (opcoes) => {
        leituras++;
        return leituras === 1 ? ateCancelar(opcoes) : Promise.resolve(json(404, { codigo: "FORA_DA_FILA" }));
      },
    });
    const assign = espiarLocation();
    renderizar({ fila: PAREADO });
    await avancarSegundos(9);
    expect(leituras).toBe(0);
    await avancarSegundos(1);
    expect(leituras).toBe(1);
    await avancarSegundos(12);
    expect(assentosPedidos(espiao)).toBe(2);
    if (destino === "abre") {
      expect(assign).toHaveBeenCalledWith("/");
    } else {
      expect(screen.getByText("Você não está mais na fila.")).toBeVisible();
      expect(status()).toHaveTextContent("O encontro não começou a tempo e você saiu da fila.");
      await avancarSegundos(60);
      expect(assentosPedidos(espiao)).toBe(2);
      expect(assign).not.toHaveBeenCalled();
    }
  });
});

describe("sessão expirada invalida os efeitos da fila", () => {
  it("pareadoTardioNaoPedeAssentoEnquantoLoginCarrega", async () => {
    vi.useFakeTimers();
    const login = adiada<undefined>();
    const espiao = prepararFetch({ "GET /api/fila": () => Promise.resolve(json(401)) });
    const assign = espiarLocation();
    const falso = renderizar({ loginPendente: login.promessa });
    falso.reconectar();
    await act(() => vi.advanceTimersByTimeAsync(0));
    falso.emitir("fila.pareado", { encontroId: "enc-1", cenario: "terraco" });
    window.dispatchEvent(new Event("online"));
    await avancarSegundos(65);
    expect(pedidos(espiao)).toEqual(["GET /api/fila"]);
    expect(assign).not.toHaveBeenCalled();
    login.resolver(undefined);
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
  });

  it.each(["resolve", "rejeita"] as const)("assentoPendenteQue %sDepoisDo401NaoVenceLogin", async (resultado) => {
    vi.useFakeTimers();
    const login = adiada<undefined>();
    const assento = adiada<Response>();
    const espiao = prepararFetch({
      "POST /api/encontros/enc-1/assento": () => assento.promessa,
      "GET /api/fila": () => Promise.resolve(json(401)),
    });
    const assign = espiarLocation();
    const falso = renderizar({ fila: PAREADO, loginPendente: login.promessa });
    falso.reconectar();
    await act(() => vi.advanceTimersByTimeAsync(0));
    if (resultado === "resolve") assento.resolver(json(200));
    else assento.rejeitar(new TypeError("rede"));
    await avancarSegundos(65);
    expect(assign).not.toHaveBeenCalled();
    expect(pedidos(espiao)).toEqual(["POST /api/encontros/enc-1/assento", "GET /api/fila"]);
    login.resolver(undefined);
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
  });

  it.each(["resolve", "rejeita"] as const)("getDeRecuperacaoQue %sDepoisDo401NaoAgendaAssento", async (resultado) => {
    vi.useFakeTimers();
    const login = adiada<undefined>();
    const leitura = adiada<Response>();
    let leituras = 0;
    const espiao = prepararFetch({
      "POST /api/encontros/enc-1/assento": () => Promise.resolve(json(503)),
      "GET /api/fila": () => (++leituras === 1 ? leitura.promessa : Promise.resolve(json(401))),
    });
    const assign = espiarLocation();
    const falso = renderizar({ fila: PAREADO, loginPendente: login.promessa });
    await act(() => vi.advanceTimersByTimeAsync(0));
    falso.reconectar();
    await act(() => vi.advanceTimersByTimeAsync(0));
    if (resultado === "resolve") leitura.resolver(json(200, PAREADO));
    else leitura.rejeitar(new TypeError("rede"));
    await avancarSegundos(65);
    expect(pedidos(espiao)).toEqual(["POST /api/encontros/enc-1/assento", "GET /api/fila", "GET /api/fila"]);
    expect(assign).not.toHaveBeenCalled();
    login.resolver(undefined);
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
  });

  it.each(["assento", "recuperação"] as const)("401NoPedidoDe %sTambemLevaAoLogin", async (origem) => {
    vi.useFakeTimers();
    const espiao = prepararFetch({
      "POST /api/encontros/enc-1/assento": () => Promise.resolve(json(origem === "assento" ? 401 : 503)),
      "GET /api/fila": () => Promise.resolve(json(401)),
    });
    espiarLocation();
    renderizar({ fila: PAREADO });
    await avancarSegundos(65);
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
    expect(assentosPedidos(espiao)).toBe(1);
  });

  it("sairPendenteNaoDesviaDoLoginNemRepoeCache", async () => {
    vi.useFakeTimers();
    const login = adiada<undefined>();
    const saida = adiada<Response>();
    prepararFetch({ "DELETE /api/fila": () => saida.promessa, "GET /api/fila": () => Promise.resolve(json(401)) });
    const falso = renderizar({ loginPendente: login.promessa });
    fireEvent.click(screen.getByRole("button", { name: "Sair da fila" }));
    falso.reconectar();
    await act(() => vi.advanceTimersByTimeAsync(0));
    saida.resolver(json(204));
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(falso.cliente.getQueryData(["fila"])).toBeUndefined();
    login.resolver(undefined);
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
  });

  it("falhaTardiaAoEntrarNaoMostraErroDepoisDo401", async () => {
    vi.useFakeTimers();
    const login = adiada<undefined>();
    const entrada = adiada<Response>();
    prepararFetch({ "POST /api/fila": () => entrada.promessa, "GET /api/fila": () => Promise.resolve(json(401)) });
    const falso = renderizar({ fila: null, loginPendente: login.promessa });
    fireEvent.click(screen.getByRole("button", { name: "Entrar na fila de novo" }));
    falso.reconectar();
    await act(() => vi.advanceTimersByTimeAsync(0));
    entrada.rejeitar(new TypeError("rede"));
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(screen.getByRole("alert")).toBeEmptyDOMElement();
    login.resolver(undefined);
    await act(() => vi.advanceTimersByTimeAsync(0));
    expect(screen.getByRole("heading", { name: "Tela de entrar" })).toBeVisible();
  });
});
