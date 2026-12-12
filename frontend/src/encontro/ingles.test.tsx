import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ApiDoCenario } from "../api/cliente";
import type { MensagemDoEncontro } from "../api/chat";
import type { Visao } from "../dominio/visao";
import type { Canal } from "../eventos/canal";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";

// As partes de outras pastas têm os próprios testes em inglês; aqui só conta o que é do encontro.
vi.mock("../moderacao/AcoesDeSeguranca", () => ({ AcoesDeSeguranca: () => null }));
vi.mock("../moderacao/DenunciarDialogo", () => ({ DenunciarDialogo: () => null }));
vi.mock("../componentes/Moldura", () => ({ Moldura: () => null }));

/** Dados das pessoas: passam intactos dentro da tela em inglês. */
const DADOS = ["Você e João", "Não é uma mensagem do Duora"];
const [PAR, MENSAGEM] = DADOS;

const ATRIBUTOS = ["aria-label", "alt", "title", "placeholder"];

/** Todo texto visível ou lido em voz alta no documento. */
function textosDaPagina(): string[] {
  const deAtributos = ATRIBUTOS.flatMap((nome) =>
    [...document.body.querySelectorAll(`[${nome}]`)].map((el) => el.getAttribute(nome) ?? ""),
  );
  return [document.body.textContent, document.title, ...deAtributos];
}

function esperarSemPortugues(): void {
  const textos = textosDaPagina();
  expect(textos.join("").trim()).not.toBe("");
  expect(textos.flatMap((texto) => portuguesEm(texto, DADOS))).toEqual([]);
}

function canalFalso() {
  const assinantes = new Map<string, Set<(dados: unknown) => void>>();
  const canal: Canal = {
    assinar: (nome, fn) => {
      const conjunto = assinantes.get(nome) ?? new Set();
      conjunto.add(fn as (dados: unknown) => void);
      assinantes.set(nome, conjunto);
      return () => {
        conjunto.delete(fn as (dados: unknown) => void);
      };
    },
    aoReconectar: () => () => undefined,
    aoMudarEstado: () => () => undefined,
    estado: () => "conectado",
    retomar: () => undefined,
  };
  return {
    canal,
    emitir: (nome: string, dados: unknown) => {
      for (const fn of assinantes.get(nome) ?? []) {
        fn(dados);
      }
    },
  };
}

const respostaJson = (corpo: unknown) =>
  new Response(JSON.stringify(corpo), { status: 200, headers: { "Content-Type": "application/json" } });

const TEXTO: MensagemDoEncontro = {
  id: "11111111-1111-1111-1111-111111111111",
  seq: 1,
  minha: false,
  tipo: "TEXTO",
  segmentos: [
    { tipo: "TEXTO", texto: MENSAGEM ?? "", url: null, dominio: null },
    { tipo: "LINK", texto: "", url: "https://example.com/a", dominio: "example.com" },
  ],
  imagem: null,
  criadaEm: "2026-11-22T12:00:00Z",
};

const IMAGEM: MensagemDoEncontro = {
  ...TEXTO,
  id: "22222222-2222-2222-2222-222222222222",
  seq: 2,
  tipo: "IMAGEM",
  segmentos: [],
  imagem: {
    id: "33333333-3333-3333-3333-333333333333",
    urlBorrada: "/api/encontro/imagens/33333333-3333-3333-3333-333333333333/borrada",
    urlNitida: "/api/encontro/imagens/33333333-3333-3333-3333-333333333333",
    largura: 10,
    altura: 10,
  },
};

const VISAO: Visao = {
  encontroId: "enc-1",
  fase: "MONTANDO",
  versao: 1,
  voce: { assento: "A", nome: "Ana" },
  parceiro: {
    assento: "B",
    nome: PAR ?? "",
    conectado: true,
    fotoBorradaUrl: "/api/fotos/44444444-4444-4444-4444-444444444444/borrada",
  },
  convite: null,
  pecas: [],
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

beforeEach(() => {
  vi.stubGlobal("matchMedia", (media: string) => ({
    media,
    matches: false,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

it("os catálogos do encontro não têm português", async () => {
  const catalogos = await importarEmIngles(async () => [await import("./textos"), await import("./textosDaConversa")]);

  expect(textosDe(catalogos).flatMap((texto) => portuguesEm(texto))).toEqual([]);
});

describe("ChatDoEncontro em inglês", () => {
  const renderizar = async (extra: object = {}) => {
    const { ChatDoEncontro } = await importarEmIngles(() => import("./ChatDoEncontro"));
    render(<ChatDoEncontro canalEventos={canalFalso().canal} aoDenunciarImagem={vi.fn()} {...extra} />);
    return userEvent.setup();
  };

  it("vazio, com erro de envio e com a mensagem longa demais", async () => {
    const usuario = await renderizar({ carregarInicial: false });
    expect(screen.getByText("No messages yet.")).toBeVisible();
    esperarSemPortugues();

    await usuario.click(screen.getByRole("button", { name: "Send" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Write a message before you send it.");

    vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(null, { status: 500 }));
    await usuario.type(screen.getByRole("textbox", { name: "Message" }), "hi");
    await usuario.click(screen.getByRole("button", { name: "Send" }));
    expect(await screen.findByText("We couldn't send your message.")).toBeVisible();
    esperarSemPortugues();
  });

  it("com texto, imagem e o aviso de saída abertos", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(respostaJson({ mensagens: [TEXTO, IMAGEM] }));
    const usuario = await renderizar({ aoDenunciarMensagem: vi.fn() });

    expect(await screen.findByText(MENSAGEM ?? "", { exact: false })).toBeVisible();
    esperarSemPortugues();
    await usuario.click(screen.getByRole("button", { name: "View image" }));
    await usuario.click(screen.getByRole("button", { name: "example.com" }));

    const dialogo = screen.getByRole("dialog", { name: "You're about to leave Duora" });
    expect(dialogo).toHaveAccessibleDescription("This link goes to example.com.");
    expect(within(dialogo).getByRole("button", { name: "Report link" })).toBeVisible();
    expect(within(dialogo).getByRole("link", { name: "Open example.com" })).toBeVisible();
    esperarSemPortugues();
  });
});

describe("ImagensDoEncontro em inglês", () => {
  it.each([
    { voce: false, parceiro: false, habilitadas: false },
    { voce: true, parceiro: false, habilitadas: false },
    { voce: true, parceiro: true, habilitadas: true },
  ])("%j", async (imagens) => {
    const { ImagensDoEncontro } = await importarEmIngles(() => import("./ImagensDoEncontro"));
    render(<ImagensDoEncontro imagens={imagens} />);

    esperarSemPortugues();
  });

  it("o aviso antes de permitir e a falha ao permitir", async () => {
    const usuario = userEvent.setup();
    const { ImagensDoEncontro } = await importarEmIngles(() => import("./ImagensDoEncontro"));
    render(<ImagensDoEncontro imagens={{ voce: false, parceiro: false, habilitadas: false }} />);

    await usuario.click(screen.getByRole("button", { name: "Allow images" }));
    const dialogo = screen.getByRole("dialog", { name: "Allow image sharing" });
    esperarSemPortugues();

    vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(null, { status: 500 }));
    await usuario.click(within(dialogo).getByRole("checkbox", { name: "I understand the rules" }));
    await usuario.click(within(dialogo).getByRole("button", { name: "Allow" }));
    expect(await screen.findByText("We couldn't update your image settings.")).toBeInTheDocument();
    esperarSemPortugues();
  });
});

it("Cronometro em inglês, no singular e no plural", async () => {
  vi.useFakeTimers();
  try {
    vi.setSystemTime(new Date("2026-12-01T15:00:00Z"));
    const { Cronometro } = await importarEmIngles(() => import("./Cronometro"));
    const avisar = vi.fn();
    const encontro = { id: "e", terminaEm: "2026-12-01T15:05:00Z", avisoFinal: true, pedidoDeEncerrar: null };
    render(<Cronometro encontro={encontro} aoAvisar={avisar} />);

    expect(screen.getByRole("timer")).toHaveTextContent("5 min left");
    expect(avisar).toHaveBeenCalledWith("5 minutes left.");
    act(() => {
      vi.advanceTimersByTime(4 * 60_000);
    });
    expect(screen.getByRole("timer")).toHaveTextContent("1 min left");
  } finally {
    vi.useRealTimers();
  }
});

it("PedidoDeEncerrar em inglês, com e sem o nome do par", async () => {
  const { PedidoDeEncerrar } = await importarEmIngles(() => import("./PedidoDeEncerrar"));
  const pedir = (deVoce: boolean, nomeParceiro: string | null) => (
    <PedidoDeEncerrar pedido={{ deVoce }} nomeParceiro={nomeParceiro} aoAceitar={vi.fn()} aoRecusar={vi.fn()} />
  );
  const { rerender } = render(pedir(true, null));
  expect(screen.getByText("You asked to end now. Waiting for the other person to reply.")).toBeVisible();

  rerender(pedir(false, null));
  expect(screen.getByRole("group", { name: "The other person wants to end the hangout now." })).toBeVisible();
  esperarSemPortugues();

  rerender(pedir(false, PAR ?? ""));
  expect(screen.getByRole("group", { name: `${PAR ?? ""} wants to end the hangout now.` })).toBeVisible();
  esperarSemPortugues();
});

it("SairDoEncontro em inglês", async () => {
  const usuario = userEvent.setup();
  const { SairDoEncontro } = await importarEmIngles(() => import("./SairDoEncontro"));
  const { rerender } = render(<SairDoEncontro aoConfirmar={vi.fn()} />);

  await usuario.click(screen.getByRole("button", { name: "Leave" }));
  expect(screen.getByRole("group", { name: "Leave now? You'll go straight to your decision." })).toBeVisible();
  esperarSemPortugues();
  rerender(<SairDoEncontro enviando aoConfirmar={vi.fn()} />);
  esperarSemPortugues();
});

it.each(["sem-encontro", "sessao-expirada", "falha"] as const)("EstadoDoEncontro em inglês: %s", async (motivo) => {
  const { EstadoDoEncontro } = await importarEmIngles(() => import("./EstadoDoEncontro"));
  render(
    <EstadoDoEncontro
      estado={{ tela: "encontro-indisponivel", motivo, titulo: "Title", texto: "Text" }}
      aoTentarDeNovo={vi.fn()}
    />,
  );

  esperarSemPortugues();
});

it.each([VISAO.parceiro, null])("CabecalhoDoEncontro em inglês, parceiro %j", async (parceiro) => {
  const { CabecalhoDoEncontro } = await importarEmIngles(() => import("./CabecalhoDoEncontro"));
  const nada = vi.fn();
  render(
    <CabecalhoDoEncontro
      visao={{ ...VISAO, parceiro }}
      aoSair={nada}
      aoDenunciar={nada}
      aoBloquear={nada}
      aoAvisar={nada}
    />,
  );

  esperarSemPortugues();
  if (parceiro === null) {
    expect(screen.getByText("Waiting for the other person")).toBeVisible();
  } else {
    expect(screen.getByAltText(`Photo of ${parceiro.nome}`)).toBeInTheDocument();
  }
});

it("TelaDoEncontro em inglês, com a contagem de mensagens não lidas", async () => {
  vi.spyOn(globalThis, "fetch").mockImplementation(() => Promise.resolve(respostaJson({ mensagens: [] })));
  const { TelaDoEncontro, terracoEmIngles } = await importarEmIngles(async () => ({
    ...(await import("./TelaDoEncontro")),
    ...(await import("../teste/cenariosEmIngles")),
  }));
  const { canal, emitir } = canalFalso();
  const api: ApiDoCenario = {
    obterSala: vi.fn().mockResolvedValue({ naoMudou: false, visao: VISAO, etag: '"e1"' }),
    moverPeca: vi.fn(),
    sinalizar: vi.fn(),
    marcarPronto: vi.fn(),
    pedirAjuste: vi.fn(),
    recusarAjuste: vi.fn(),
    tocarAbertura: vi.fn(),
    sair: vi.fn(),
  };
  render(<TelaDoEncontro cenario={terracoEmIngles()} api={api} canalEventos={canal} aoNavegar={vi.fn()} />);

  expect(await screen.findByRole("tab", { name: "Scene" })).toBeInTheDocument();
  expect(screen.getByRole("tab", { name: "Chat" })).toBeInTheDocument();
  act(() => {
    emitir("chat.encontro.mensagem", TEXTO);
  });
  expect(screen.getByRole("tab", { name: "Chat (1)" })).toBeInTheDocument();
  // O painel de voz é da pasta voz, traduzida e testada lá.
  esperarSemPortugues();
});
