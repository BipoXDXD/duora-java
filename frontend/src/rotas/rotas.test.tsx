import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import {
  createMemoryRouter,
  type LoaderFunctionArgs,
  type RouteObject,
  RouterProvider,
  UNSAFE_createMemoryHistory as createMemoryHistory,
  UNSAFE_createRouter as createRouter,
} from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { stubarFetch } from "../teste/fetchFalso";
import { CAMINHOS_DA_CASCA, PREFIXOS_DA_CASCA } from "./caminhosDaCasca";
import { guardarConvitePendente, haConvitePendente } from "./convitePendente";
import { CAMINHO_DA_VERIFICACAO, criarRotas, isolarDocumentoDaVerificacao } from "./rotas";

/** O cabeçalho que o redirectDocument (react-router 7.18.6) põe para o roteador recarregar o documento. */
const RECARGA_DO_DOCUMENTO = "X-Remix-Reload-Document";

// O chunk da confirmação não baixa: o import() da rota rejeita, como num deploy novo com a aba velha.
vi.mock("../telas/conta/ConfirmarEntrada", () => {
  throw new TypeError("Failed to fetch dynamically imported module");
});

beforeEach(() => {
  // O rodapé lê as versões legais; os outros pedidos (a conta, nas rotas com guarda) ficam sem resposta.
  stubarFetch();
});

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
  sessionStorage.clear();
});

function rotasDaCasca(
  caminhoDaCarga: string,
  {
    clienteDeConsulta = new QueryClient(),
    conviteDoLink = null,
  }: { clienteDeConsulta?: QueryClient; conviteDoLink?: string | null } = {},
): RouteObject[] {
  return criarRotas({
    clienteDeConsulta,
    tomarTokenDoLink: () => null,
    tomarConviteDoLink: () => conviteDoLink,
    caminhoDaCarga,
  });
}

/** A filha da raiz com este path ("*" para a não encontrada). */
function filha(rotas: RouteObject[], path: string): RouteObject {
  const rota = rotas[0]?.children?.find((candidata) => candidata.path === path);
  if (rota === undefined) {
    throw new Error(`sem a rota ${path}`);
  }
  return rota;
}

/** Roda o loader da rota como o roteador faria ao navegar para `caminho`. */
async function carregar(rota: RouteObject, caminho: string): Promise<unknown> {
  if (typeof rota.loader !== "function") {
    throw new Error(`a rota ${rota.path ?? ""} não tem loader`);
  }
  const url = new URL(caminho, "http://localhost");
  const argumentos = { request: new Request(url), url, pattern: rota.path ?? "", params: {}, context: undefined };
  // Num async, o throw síncrono do loader vira rejeição, como no roteador.
  const resultado: unknown = await rota.loader(argumentos as LoaderFunctionArgs);
  return resultado;
}

/** O redirect lançado pelo loader (uma Response); falha se o loader não redireciona. */
async function redirectDe(promessa: Promise<unknown>): Promise<Response> {
  try {
    await promessa;
  } catch (lancado) {
    if (lancado instanceof Response) {
      return lancado;
    }
    throw lancado;
  }
  throw new Error("esperava um redirect");
}

/** O chunk de uma tela que não baixa (deploy novo com a aba velha, rede caída). */
function chunkQueFalha(): Promise<never> {
  return Promise.reject(new TypeError("Failed to fetch dynamically imported module"));
}

/**
 * Um roteador de dados em `inicial`, com uma janela falsa: o jsdom não deixa espionar
 * location.assign, e é por ela que o roteador recarrega o documento num redirectDocument.
 */
function roteadorComJanela(filhas: RouteObject[], inicial: string) {
  const recarregar = vi.fn<(destino: string) => void>();
  const janela = {
    document: { createElement: () => ({}) },
    location: { origin: "http://localhost", assign: recarregar, replace: recarregar },
    sessionStorage: { getItem: () => null, setItem: () => undefined },
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  };
  const roteador = createRouter({
    routes: [{ path: "/", children: filhas }],
    history: createMemoryHistory({ initialEntries: [inicial] }),
    window: janela as unknown as Window,
  }).initialize();
  return { roteador, recarregar };
}

/** Os caminhos completos das rotas (o index fica com o caminho do pai), sem a não encontrada. */
function caminhosDasRotas(rotas: RouteObject[], pai = ""): string[] {
  return rotas.flatMap((rota) => {
    if (rota.path === "*") {
      return [];
    }
    const base = rota.path === "/" ? "" : (rota.path ?? "");
    const caminho = rota.index === true ? pai : base.startsWith("/") ? base : `${pai}/${base}`;
    const proximoPai = rota.path === "/" ? "" : caminho;
    return rota.children === undefined ? [caminho] : caminhosDasRotas(rota.children, proximoPai);
  });
}

function contaNoEstado(estado: string) {
  return { estado, cadastroConcluido: estado === "ATIVA", verificada: estado === "ATIVA" };
}

/** Responde cada caminho da API com o corpo dado (null vira 204); o resto fica sem resposta. */
function responderAPI(respostas: Record<string, unknown>) {
  return stubarFetch((entrada) => {
    const caminho = typeof entrada === "string" ? entrada : "";
    if (!(caminho in respostas)) {
      return new Promise<Response>(() => {});
    }
    const corpo = respostas[caminho];
    return Promise.resolve(
      corpo === null
        ? new Response(null, { status: 204 })
        : new Response(JSON.stringify(corpo), { headers: { "Content-Type": "application/json" } }),
    );
  });
}

function abrirEm(caminho: string): void {
  const clienteDeConsulta = new QueryClient();
  const roteador = createMemoryRouter(
    criarRotas({
      clienteDeConsulta,
      tomarTokenDoLink: () => null,
      tomarConviteDoLink: () => null,
      caminhoDaCarga: caminho,
    }),
    {
      initialEntries: [caminho],
    },
  );
  render(
    <QueryClientProvider client={clienteDeConsulta}>
      <RouterProvider router={roteador} />
    </QueryClientProvider>,
  );
}

describe("criarRotas", () => {
  it("caminhosDaCascaSaoOsDasRotas", () => {
    const rotas = rotasDaCasca("/entrar");
    const caminhos = caminhosDasRotas(rotas);

    expect(caminhos.filter((caminho) => !caminho.includes(":"))).toEqual([...CAMINHOS_DA_CASCA]);
    expect([
      ...new Set(
        caminhos.filter((caminho) => caminho.includes(":")).map((caminho) => caminho.replace(/^(\/[^/]+\/).*$/, "$1")),
      ),
    ]).toEqual([...PREFIXOS_DA_CASCA]);
  });

  it("adminCarregaLazyEPassaParametroDaRota", async () => {
    responderAPI({
      "/api/admin/eu": { admin: true },
      "/api/admin/denuncias/den-123": {
        id: "den-123",
        motivo: "ASSEDIO",
        severidade: "P1",
        origem: "PESSOA",
        detalhe: null,
        denunciadoApelido: "Bia",
        denunciadoFotoBorrada: null,
        denuncianteApelido: "Ana",
        situacaoDoDenunciado: "ATIVA",
        outrasPendentesContraODenunciado: 0,
        criadaEm: "2026-12-06T00:00:00Z",
        prazo: "2026-12-06T12:00:00Z",
        vencida: false,
        clipeDuracaoMs: null,
        conteudo: { disponivel: true, contexto: "ENCONTRO", cenario: null, itens: [] },
      },
    });

    abrirEm("/admin/denuncias/den-123");

    expect(await screen.findByRole("heading", { level: 1, name: "Análise da denúncia" })).toBeInTheDocument();
    expect(await screen.findByText("Bia")).toBeInTheDocument();
  });

  it("verificacaoParaAdminRecarregaODocumento", async () => {
    const resposta = await redirectDe(carregar(filha(rotasDaCasca(CAMINHO_DA_VERIFICACAO), "admin"), "/admin"));

    expect(resposta.status).toBe(302);
    expect(resposta.headers.get("Location")).toBe("/admin");
    expect(resposta.headers.get(RECARGA_DO_DOCUMENTO)).toBe("true");
  });

  it("encontrarAnonimoVaiParaEntrar", async () => {
    responderAPI({ "/api/conta": null });

    const resposta = await redirectDe(carregar(filha(rotasDaCasca("/encontrar"), "encontrar"), "/encontrar"));

    expect(resposta.headers.get("Location")).toBe("/entrar");
  });

  it("encontrarAguardandoVaiParaVerificacao", async () => {
    const fetchFalso = responderAPI({ "/api/conta": contaNoEstado("AGUARDANDO_VERIFICACAO") });

    const resposta = await redirectDe(carregar(filha(rotasDaCasca("/encontrar"), "encontrar"), "/encontrar"));

    expect(resposta.headers.get("Location")).toBe("/verificacao");
    expect(fetchFalso.mock.calls.map(([entrada]) => entrada)).not.toContain("/api/fila");
  });

  it("conviteAnonimoNaoRedirecionaEGuardaOToken", async () => {
    responderAPI({ "/api/conta": null });

    const dados = await carregar(filha(rotasDaCasca("/convite", { conviteDoLink: "abc" }), "convite"), "/convite");

    expect(dados).toEqual({ conta: null, convite: "abc" });
    expect(haConvitePendente(Date.now())).toBe(true);
  });

  it("revisitarOConviteNaoRenovaOPrazo", async () => {
    responderAPI({ "/api/conta": null });
    const guardadoEm = Date.now() - 3_000_000;
    guardarConvitePendente("guardado", guardadoEm);

    const dados = await carregar(filha(rotasDaCasca("/convite"), "convite"), "/convite");

    expect(dados).toEqual({ conta: null, convite: "guardado" });
    // O prazo segue contando da primeira guarda: 1 h depois dela, o convite já venceu.
    expect(haConvitePendente(guardadoEm + 3_599_999)).toBe(true);
    expect(haConvitePendente(guardadoEm + 3_600_000)).toBe(false);
  });

  it("conviteAtivoUsaOTokenGuardado", async () => {
    responderAPI({ "/api/conta": contaNoEstado("ATIVA") });
    guardarConvitePendente("guardado", Date.now());

    const dados = await carregar(filha(rotasDaCasca("/convite"), "convite"), "/convite");

    expect(dados).toEqual({ conta: contaNoEstado("ATIVA"), convite: "guardado" });
    expect(haConvitePendente(Date.now())).toBe(false);
  });

  it("conviteNaoSeGastaQuandoALeituraDaContaFalha", async () => {
    let conviteDoLink: string | null = "abc";
    const rotas = criarRotas({
      clienteDeConsulta: new QueryClient(),
      tomarTokenDoLink: () => null,
      tomarConviteDoLink: () => {
        const convite = conviteDoLink;
        conviteDoLink = null;
        return convite;
      },
      caminhoDaCarga: "/convite",
    });
    let contaResponde = false;
    stubarFetch(() =>
      Promise.resolve(
        contaResponde
          ? new Response(JSON.stringify(contaNoEstado("ATIVA")), { headers: { "Content-Type": "application/json" } })
          : new Response(null, { status: 503 }),
      ),
    );

    await expect(carregar(filha(rotas, "convite"), "/convite")).rejects.toThrow();
    contaResponde = true;

    expect(await carregar(filha(rotas, "convite"), "/convite")).toEqual({
      conta: contaNoEstado("ATIVA"),
      convite: "abc",
    });
  });

  it("conviteNaoRevalida", () => {
    const convite = filha(rotasDaCasca("/convite"), "convite");

    expect(typeof convite.shouldRevalidate === "function" && convite.shouldRevalidate({} as never)).toBe(false);
  });

  it("movimentoQueFalhaNaoDerrubaAEncontrar", async () => {
    // Tudo no cache, menos o movimento: só ele sai para a rede, e responde 500.
    const clienteDeConsulta = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
    const perfil = { apelido: "Lua" };
    const localizacao = { consentida: false, atualizadaEm: null };
    clienteDeConsulta.setQueryData(["conta"], contaNoEstado("ATIVA"));
    clienteDeConsulta.setQueryData(["perfil"], perfil);
    clienteDeConsulta.setQueryData(["fila"], null);
    clienteDeConsulta.setQueryData(["perfil", "localizacao"], localizacao);
    stubarFetch(() => Promise.resolve(new Response(null, { status: 500 })));

    const dados = await carregar(filha(rotasDaCasca("/encontrar", { clienteDeConsulta }), "encontrar"), "/encontrar");

    expect(dados).toEqual({ perfil, fila: null, movimento: null, localizacao });
  });

  it("movimentoQueFalhaNaoDerrubaAFila", async () => {
    const clienteDeConsulta = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
    const localizacao = { consentida: false, atualizadaEm: null };
    clienteDeConsulta.setQueryData(["conta"], contaNoEstado("ATIVA"));
    clienteDeConsulta.setQueryData(["fila"], null);
    clienteDeConsulta.setQueryData(["perfil", "localizacao"], localizacao);
    stubarFetch(() => Promise.resolve(new Response(null, { status: 500 })));

    const dados = await carregar(
      filha(rotasDaCasca("/encontrar/fila", { clienteDeConsulta }), "encontrar/fila"),
      "/encontrar/fila",
    );

    expect(dados).toEqual({ fila: null, movimento: null, localizacao });
  });

  it("perfilComContaAguardandoVaiParaVerificacao", async () => {
    const fetchFalso = responderAPI({ "/api/conta": contaNoEstado("AGUARDANDO_VERIFICACAO") });

    const resposta = await redirectDe(carregar(filha(rotasDaCasca("/perfil"), "perfil"), "/perfil"));

    expect(resposta.headers.get("Location")).toBe("/verificacao");
    expect(fetchFalso.mock.calls.map(([entrada]) => entrada)).not.toContain("/api/perfil");
  });

  it("perfilAnonimoVaiParaEntrar", async () => {
    responderAPI({ "/api/conta": null });

    const resposta = await redirectDe(carregar(filha(rotasDaCasca("/perfil"), "perfil"), "/perfil"));

    expect(resposta.headers.get("Location")).toBe("/entrar");
  });

  it("perfisComIdAbreATelaDeOutraPessoa", async () => {
    const fetchFalso = responderAPI({
      "/api/conta": contaNoEstado("ATIVA"),
      "/api/perfis/conta-da-ana": { apelido: "Ana", foto: null, pronomes: null, verificado: true },
    });

    abrirEm("/perfis/conta-da-ana");

    expect(await screen.findByRole("heading", { level: 1, name: "Ana" })).toBeInTheDocument();
    expect(fetchFalso.mock.calls.map(([entrada]) => entrada)).toContain("/api/perfis/conta-da-ana");
  });

  it("recarregarUrlDaConversaFunciona", async () => {
    // O jsdom não fornece o transporte SSE; o canal continua real, sobre esta fonte sem rede.
    vi.stubGlobal(
      "EventSource",
      class extends EventTarget {
        readyState = 0;
        close() {
          this.readyState = 2;
        }
      },
    );
    responderAPI({
      "/api/conta": contaNoEstado("ATIVA"),
      "/api/conexoes/conexao-lua/perfil": {
        apelido: "Lua",
        idade: 28,
        intencao: ["AMIZADE"],
        bio: "",
        fotoUrl: null,
        pronomes: null,
        orientacao: null,
        verificado: true,
      },
      "/api/conexoes/conexao-lua/mensagens": { mensagens: [] },
    });

    abrirEm("/conexoes/conexao-lua");

    expect(await screen.findByRole("heading", { level: 1, name: "Conversa com Lua" })).toBeVisible();
    expect(screen.getByRole("link", { name: "Ver perfil" })).toHaveAttribute("href", "/conexoes/conexao-lua/perfil");
  });

  it("perfisComIdMalformadoMostraPerfilIndisponivel", async () => {
    // O back recusa o id que não é UUID com 400 REQUISICAO_INVALIDA: a tela é a mesma do 404.
    const recusa = { codigo: "REQUISICAO_INVALIDA", mensagem: "Requisição inválida" };
    stubarFetch((entrada) =>
      Promise.resolve(
        entrada === "/api/perfis/nao-e-uuid"
          ? new Response(JSON.stringify(recusa), {
              status: 400,
              headers: { "Content-Type": "application/problem+json" },
            })
          : new Response(JSON.stringify(contaNoEstado("ATIVA")), { headers: { "Content-Type": "application/json" } }),
      ),
    );

    abrirEm("/perfis/nao-e-uuid");

    expect(await screen.findByRole("heading", { level: 1, name: "Perfil indisponível" })).toBeInTheDocument();
  });

  it("primeiraCargaMostraCarregandoNaMolduraAteATelaChegar", async () => {
    // A leitura da conta, no guarda do /cadastro, nunca responde: a casca fica na primeira carga.
    abrirEm("/cadastro");

    const principal = await screen.findByRole("main");
    expect(within(principal).getByRole("status")).toHaveTextContent("Carregando…");
    expect(screen.getByRole("contentinfo")).toBeInTheDocument();
  });

  it("falhaDoChunkDaConfirmacaoMostraOErroDaCascaNaMoldura", async () => {
    abrirEm("/entrar/confirmar");

    const titulo = await screen.findByRole("heading", { level: 1, name: "Não conseguimos abrir esta página" });
    expect(screen.getByRole("main")).toContainElement(titulo);
    expect(screen.getByRole("button", { name: "Tentar de novo" })).toBeInTheDocument();
    expect(screen.getByRole("contentinfo")).toBeInTheDocument();
  });

  it("rotasPublicasDeModeracaoAbremSemSessao", async () => {
    abrirEm("/conta/indisponivel");
    expect(await screen.findByRole("heading", { level: 1, name: "Conta indisponível" })).toBeInTheDocument();

    abrirEm("/recurso");
    expect(await screen.findByRole("heading", { level: 1, name: "Pedir revisão" })).toBeInTheDocument();
  });
});

describe("isolarDocumentoDaVerificacao", () => {
  it("verificacaoAbertaPeloRoteadorRecarregaODocumento", async () => {
    const resposta = await redirectDe(carregar(filha(rotasDaCasca("/conta"), "verificacao"), "/verificacao"));

    expect(resposta.status).toBe(302);
    expect(resposta.headers.get("Location")).toBe("/verificacao");
    expect(resposta.headers.get(RECARGA_DO_DOCUMENTO)).toBe("true");
  });

  it("saidaDaVerificacaoPeloRoteadorRecarregaODocumento", async () => {
    const resposta = await redirectDe(carregar(filha(rotasDaCasca(CAMINHO_DA_VERIFICACAO), "termos"), "/termos?x=1"));

    expect(resposta.status).toBe(302);
    expect(resposta.headers.get("Location")).toBe("/termos?x=1");
    expect(resposta.headers.get(RECARGA_DO_DOCUMENTO)).toBe("true");
  });

  it("rotaSemLoaderTambemSaiPorDocumento", async () => {
    const resposta = await redirectDe(carregar(filha(rotasDaCasca(CAMINHO_DA_VERIFICACAO), "*"), "/qualquer/coisa"));

    expect(resposta.headers.get("Location")).toBe("/qualquer/coisa");
    expect(resposta.headers.get(RECARGA_DO_DOCUMENTO)).toBe("true");
  });

  it("recargaSaiMesmoComOChunkDoDestinoFalhando", async () => {
    const filhas = isolarDocumentoDaVerificacao(
      [{ path: "conta" }, { path: "verificacao", lazy: chunkQueFalha }],
      "/conta",
    );
    const { roteador, recarregar } = roteadorComJanela(filhas, "/conta");

    await roteador.navigate("/verificacao");

    expect(recarregar).toHaveBeenCalledExactlyOnceWith("/verificacao");
    expect(roteador.state.errors).toBeNull();
    roteador.dispose();
  });

  it("rotaTrocadaSoTemPathELoader", () => {
    const [verificacao] = isolarDocumentoDaVerificacao(
      [{ path: "verificacao", id: "v", loader: () => null, lazy: chunkQueFalha, shouldRevalidate: () => true }],
      "/conta",
    );

    expect(Object.keys(verificacao ?? {}).sort()).toEqual(["loader", "path"]);
  });

  it.each(["conta", "cadastro"])("%sNoDocumentoDaVerificacaoNaoLeAConta", async (path) => {
    const fetchFalso = stubarFetch();

    const resposta = await redirectDe(carregar(filha(rotasDaCasca(CAMINHO_DA_VERIFICACAO), path), `/${path}`));

    expect(resposta.headers.get(RECARGA_DO_DOCUMENTO)).toBe("true");
    expect(fetchFalso.mock.calls.map(([entrada]) => entrada)).not.toContain("/api/conta");
  });

  it("verificacaoNoDocumentoProprioChamaOLoaderOriginal", async () => {
    const original = vi.fn(() => "dados da verificação");
    const [verificacao] = isolarDocumentoDaVerificacao([{ path: "verificacao", loader: original }], "/verificacao");

    expect(await carregar(verificacao ?? {}, "/verificacao")).toBe("dados da verificação");
    expect(original).toHaveBeenCalledOnce();
  });

  it("foraDaVerificacaoNadaMuda", () => {
    const filhas: RouteObject[] = [{ path: "conta", loader: () => null }, { path: "termos" }, { path: "*" }];

    const isoladas = isolarDocumentoDaVerificacao(filhas, "/conta");

    expect(isoladas).toHaveLength(filhas.length);
    isoladas.forEach((rota, indice) => {
      expect(rota).toBe(filhas[indice]);
    });
  });
});

describe("isolamento dos documentos de voz", () => {
  const conversaA = "/conexoes/3f2a9c1e-0000-4000-8000-000000000001";
  const conversaB = "/conexoes/3f2a9c1e-0000-4000-8000-000000000002";
  const conversaCodificada = "/%63onexoes/3f2a9c1e-0000-4000-8000-000000000001";
  const conversaInvalidaCodificada = "/%63onexoes/nao-e-uuid";

  function documentos(): RouteObject[] {
    return [
      { path: "conexoes", loader: () => "lista" },
      { path: "conexoes/:id", loader: () => "conversa" },
      { path: "conexoes/:id/perfil", loader: () => "perfil" },
      { path: "verificacao", loader: () => "verificação" },
      { path: "*", loader: () => "não encontrada" },
    ];
  }

  // Quebra: a troca por SPA conserva uma Permissions Policy diferente da exigida pelo destino.
  it.each([
    ["lista para voz", "/conexoes", `${conversaA}?aba=voz#mensagens`],
    ["voz para lista", conversaA, "/conexoes?origem=conversa#lista"],
    ["voz para perfil", conversaA, `${conversaA}/perfil?aba=perfil#foto`],
    ["voz para verificação", conversaA, "/verificacao?origem=conta#prova"],
    ["verificação para voz", "/verificacao", `${conversaA}?aba=voz#mensagens`],
    ["voz para UUID inválido", conversaA, "/conexoes/nao-e-uuid"],
    ["UUID inválido para voz", "/conexoes/nao-e-uuid", conversaA],
    ["voz para prefixo codificado sem permissão", conversaA, `${conversaCodificada}?aba=voz#mensagens`],
  ])("%s recarrega o documento preservando query e hash", async (_caso, origem, destino) => {
    const filhas = isolarDocumentoDaVerificacao(documentos(), origem);
    const { roteador, recarregar } = roteadorComJanela(filhas, origem);
    try {
      await roteador.navigate(destino);

      expect(recarregar).toHaveBeenCalledExactlyOnceWith(destino);
      expect(roteador.state.errors).toBeNull();
    } finally {
      roteador.dispose();
    }
  });

  // Quebra: o router reconhece a rota decodificada, mas o isolamento recarrega a própria URL bruta.
  it.each([conversaCodificada, conversaInvalidaCodificada])(
    "carga direta em %s executa o loader sem recarregar a si propria",
    async (origem) => {
      const filhas = isolarDocumentoDaVerificacao(documentos(), origem);
      const { roteador, recarregar } = roteadorComJanela(filhas, `${origem}?aba=voz#mensagens`);
      try {
        await vi.waitFor(() => {
          expect(roteador.state.initialized || recarregar.mock.calls.length > 0).toBe(true);
        });

        expect(recarregar).not.toHaveBeenCalled();
        expect(Object.values(roteador.state.loaderData)).toContain("conversa");
        expect(roteador.state.errors).toBeNull();
      } finally {
        roteador.dispose();
      }
    },
  );

  // Quebra: decodificar também a classe de policy trata a carga codificada como voz já autorizada.
  it.each([conversaCodificada, conversaInvalidaCodificada])(
    "de %s para conversa canonica troca o documento preservando query e hash",
    async (origem) => {
      const filhas = isolarDocumentoDaVerificacao(documentos(), origem);
      const { roteador, recarregar } = roteadorComJanela(filhas, `${origem}?aba=voz#mensagens`);
      try {
        await vi.waitFor(() => {
          expect(roteador.state.initialized || recarregar.mock.calls.length > 0).toBe(true);
        });
        expect(recarregar).not.toHaveBeenCalled();

        const destino = `${conversaA}?aba=voz#mensagens`;
        await roteador.navigate(destino);

        expect(recarregar).toHaveBeenCalledExactlyOnceWith(destino);
        expect(roteador.state.errors).toBeNull();
      } finally {
        roteador.dispose();
      }
    },
  );

  // Quebra: com UUID/query iguais, o router pula o loader por reconhecer o mesmo match decodificado.
  it("deConversaCanonicaParaPrefixoCodificadoComMesmaQueryTrocaODocumento", async () => {
    const filhas = isolarDocumentoDaVerificacao(documentos(), conversaA);
    const { roteador, recarregar } = roteadorComJanela(filhas, `${conversaA}?aba=voz#mensagens`);
    try {
      await vi.waitFor(() => {
        expect(roteador.state.initialized).toBe(true);
      });
      const destino = `${conversaCodificada}?aba=voz#mensagens`;

      await roteador.navigate(destino);

      expect(recarregar).toHaveBeenCalledExactlyOnceWith(destino);
      expect(roteador.state.errors).toBeNull();
    } finally {
      roteador.dispose();
    }
  });

  // Quebra: a classificação por rota dinâmica confunde duas conversas autorizadas da mesma classe.
  it("entreConversasValidasMantemNavegacaoSpaEExecutaOLoaderDoDestino", async () => {
    const filhas = isolarDocumentoDaVerificacao(documentos(), conversaA);
    const { roteador, recarregar } = roteadorComJanela(filhas, conversaA);
    try {
      await roteador.navigate(`${conversaB}?aba=voz#mensagens`);

      expect(recarregar).not.toHaveBeenCalled();
      expect(roteador.state.location).toMatchObject({
        pathname: conversaB,
        search: "?aba=voz",
        hash: "#mensagens",
      });
      expect(Object.values(roteador.state.loaderData)).toContain("conversa");
      expect(roteador.state.errors).toBeNull();
    } finally {
      roteador.dispose();
    }
  });

  // Quebra: o classificador aceita UUID abreviado/segmento adicional e ignora a policy real da carga.
  it.each(["/conexoes/nao-e-uuid", "/conexoes/1-1-1-1-1", "/conexoes/3f2a9c1e-0000-4000-8000-000000000001/"])(
    "carga em %s nao entra em loop de recarga",
    async (origem) => {
      const filhas = isolarDocumentoDaVerificacao(documentos(), origem);
      const { roteador, recarregar } = roteadorComJanela(filhas, origem);
      try {
        await roteador.navigate(`${origem}?reler=1`);

        expect(recarregar).not.toHaveBeenCalled();
        expect(Object.values(roteador.state.loaderData)).toContain("conversa");
        expect(roteador.state.errors).toBeNull();
      } finally {
        roteador.dispose();
      }
    },
  );

  // Quebra: o lazy do destino falha antes do redirect e prende a navegação no documento sem mic.
  it("entradaNaVozRecarregaMesmoSeOChunkDaConversaFalhar", async () => {
    const filhas = isolarDocumentoDaVerificacao(
      [{ path: "conexoes" }, { path: "conexoes/:id", lazy: chunkQueFalha }],
      "/conexoes",
    );
    const { roteador, recarregar } = roteadorComJanela(filhas, "/conexoes");
    try {
      await roteador.navigate(conversaA);

      expect(recarregar).toHaveBeenCalledExactlyOnceWith(conversaA);
      expect(roteador.state.errors).toBeNull();
    } finally {
      roteador.dispose();
    }
  });

  it("entradaNaVozMarcaPathnameDeChegadaNoSessionStorage", async () => {
    const filhas = isolarDocumentoDaVerificacao(
      [{ path: "conexoes" }, { path: "conexoes/:id", lazy: chunkQueFalha }],
      "/conexoes",
    );
    const { roteador, recarregar } = roteadorComJanela(filhas, "/conexoes");
    try {
      await roteador.navigate(`${conversaA}?aba=voz#topo`);

      expect(recarregar).toHaveBeenCalledExactlyOnceWith(`${conversaA}?aba=voz#topo`);
      expect(sessionStorage.getItem("duora:chegada-por-recarga")).toBe(conversaA);
      expect(roteador.state.errors).toBeNull();
    } finally {
      roteador.dispose();
    }
  });

  // Quebra: o lazy de uma rota normal impede a saída do documento com mic liberado.
  it("saidaDaVozRecarregaMesmoSeOChunkDoPerfilFalhar", async () => {
    const filhas = isolarDocumentoDaVerificacao(
      [
        { path: "conexoes/:id", loader: () => null },
        { path: "conexoes/:id/perfil", lazy: chunkQueFalha },
      ],
      conversaA,
    );
    const { roteador, recarregar } = roteadorComJanela(filhas, conversaA);
    try {
      await roteador.navigate(`${conversaA}/perfil`);

      expect(recarregar).toHaveBeenCalledExactlyOnceWith(`${conversaA}/perfil`);
      expect(roteador.state.errors).toBeNull();
    } finally {
      roteador.dispose();
    }
  });
});
