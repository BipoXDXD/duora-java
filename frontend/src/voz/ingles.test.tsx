import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import mensagensDoServidor from "../../../src/main/resources/idioma/mensagens.en.json";
import type { Canal } from "../eventos/canal";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import type { VisaoDaChamada } from "./tipos";
import type { EstadoChamadaDeVoz, FimDaChamada, SituacaoDaVoz } from "./useChamadaDeVoz";

const OUTRA = "Você e João";
const CONEXAO = { tipo: "CONEXAO", id: "22222222-2222-4222-8222-222222222222" } as const;
const ENCONTRO = { tipo: "ENCONTRO", id: "enc-1" } as const;

const CANAL: Canal = {
  assinar: () => () => undefined,
  aoReconectar: () => () => undefined,
  aoMudarEstado: () => () => undefined,
  estado: () => "conectado",
  retomar: () => undefined,
};

function visao(extra: Partial<VisaoDaChamada> = {}): VisaoDaChamada {
  return {
    chamadaId: "11111111-1111-4111-8111-111111111111",
    contexto: CONEXAO,
    estado: "ATIVA",
    educado: false,
    versao: 1,
    negociacao: 1,
    toqueAte: null,
    participacao: "PROPRIA",
    meuMicrofone: false,
    microfoneDoOutro: false,
    ...extra,
  };
}

function voz(extra: Partial<EstadoChamadaDeVoz> = {}): EstadoChamadaDeVoz {
  const acao = () => vi.fn(() => Promise.resolve());
  return {
    visao: visao(),
    suportada: true,
    situacao: "conectada",
    fim: null,
    ocupado: false,
    meuMicrofoneLigado: false,
    outroSilenciado: false,
    reproducaoBloqueada: false,
    audioSuspenso: false,
    clipe: null,
    erro: null,
    aviso: null,
    fluxoRemoto: null,
    iniciar: acao(),
    aceitar: acao(),
    recusar: acao(),
    encerrar: acao(),
    cortarLocalmente: vi.fn(),
    retomarAqui: acao(),
    tentarDeNovo: acao(),
    ligarMicrofone: acao(),
    desligarMicrofone: acao(),
    ouvirAudio: acao(),
    alternarSilenciarOutro: vi.fn(),
    ...extra,
  };
}

const importar = () =>
  importarEmIngles(async () => ({
    ...(await import("./PainelDeVoz")),
    ...(await import("./EstadoDaVoz")),
    ...(await import("./ChamadaRecebida")),
    ...(await import("./useChamadaDeVoz")),
  }));

function esperarSemPortugues(): void {
  const rotulos = [...document.body.querySelectorAll("[aria-label]")].map((el) => el.getAttribute("aria-label") ?? "");
  expect(document.body.textContent).not.toBe("");
  expect([document.body.textContent, ...rotulos].flatMap((texto) => portuguesEm(texto, [OUTRA]))).toEqual([]);
}

const nomesDosBotoes = () => screen.getAllByRole("button").map((botao) => botao.textContent);

beforeEach(() => {
  vi.stubGlobal("RTCPeerConnection", vi.fn());
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

it("os catálogos da voz não têm português", async () => {
  const catalogos = await importarEmIngles(() => import("./textos"));

  expect(textosDe(catalogos).flatMap((texto) => portuguesEm(texto))).toEqual([]);
});

it.each([
  ["convite para ligar, na conexão", CONEXAO, { visao: null, situacao: null }, ["Start a voice call"]],
  ["convite para entrar, no encontro", ENCONTRO, { visao: null, situacao: null }, ["Join voice"]],
  ["recebendo", CONEXAO, { visao: visao({ estado: "TOCANDO", educado: true }), situacao: null }, ["Accept", "Decline"]],
  ["chamando", CONEXAO, { visao: visao({ estado: "TOCANDO" }), situacao: null }, ["Cancel"]],
  [
    "em outro aparelho",
    CONEXAO,
    { visao: visao({ participacao: "OUTRO_APARELHO" }), situacao: null },
    ["Continue here"],
  ],
  [
    "microfone desligado e áudio bloqueado",
    CONEXAO,
    { reproducaoBloqueada: true },
    ["Turn on microphone", `Mute ${OUTRA}`, "Play audio", "End"],
  ],
  [
    "microfone ligado e o outro silenciado",
    CONEXAO,
    { meuMicrofoneLigado: true, outroSilenciado: true },
    ["Turn off microphone", `Unmute ${OUTRA}`, "End"],
  ],
  ["sem conexão", CONEXAO, { situacao: "falhou" }, ["Try again", "Turn on microphone", `Mute ${OUTRA}`, "End"]],
] satisfies [string, typeof CONEXAO | typeof ENCONTRO, Partial<EstadoChamadaDeVoz>, string[]][])(
  "PainelDeVoz em inglês: %s",
  async (_caso, contexto, extra, botoes) => {
    const { PainelDeVoz } = await importar();
    render(<PainelDeVoz contexto={contexto} apelidoDoOutro={OUTRA} chamada={voz(extra)} />);

    expect(nomesDosBotoes()).toEqual(botoes);
    esperarSemPortugues();
  },
);

it("sem WebRTC, explica em inglês", async () => {
  const { PainelDeVoz } = await importar();
  render(<PainelDeVoz contexto={CONEXAO} apelidoDoOutro={OUTRA} chamada={voz({ suportada: false })} />);

  expect(screen.getByRole("status")).toHaveTextContent("Voice isn't available in this browser.");
  esperarSemPortugues();
});

it("toda situação e todo fim da chamada saem em inglês", async () => {
  const { EstadoDaVoz } = await importar();
  const situacoes: SituacaoDaVoz[] = ["conectando", "conectada", "reconectando", "indisponivel", "falhou"];
  const fins: FimDaChamada[] = ["encerrada", "nao-atendida"];
  for (const [situacao, fim] of [...situacoes.map((s) => [s, null] as const), ...fins.map((f) => [null, f] as const)]) {
    render(<EstadoDaVoz situacao={situacao} fim={fim} />);
    esperarSemPortugues();
    cleanup();
  }
});

it("o aviso de voz fora do ar é o mesmo do servidor", async () => {
  const { TEXTO_VOZ_FORA_DO_AR } = await importar();

  expect(TEXTO_VOZ_FORA_DO_AR).toBe(
    mensagensDoServidor["A voz está fora do ar agora. Vocês podem continuar pelo chat."],
  );
});

it("a falha sem mensagem do servidor sai em inglês", async () => {
  const usuario = userEvent.setup();
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>((_url, opcoes) =>
      Promise.resolve(new Response(null, { status: opcoes?.method === "POST" ? 500 : 404 })),
    ),
  );
  const { PainelDeVoz } = await importar();
  render(<PainelDeVoz contexto={CONEXAO} apelidoDoOutro={OUTRA} canalEventos={CANAL} />);

  await usuario.click(await screen.findByRole("button", { name: "Start a voice call" }));
  expect(await screen.findByText("We couldn't continue the voice call.")).toBeVisible();
  esperarSemPortugues();
});

it("ChamadaRecebida em inglês", async () => {
  const recebida = visao({ estado: "TOCANDO", educado: true, participacao: "AINDA_NAO_ENTROU" });
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(() =>
      Promise.resolve(
        new Response(JSON.stringify(recebida), { status: 200, headers: { "Content-Type": "application/json" } }),
      ),
    ),
  );
  const { ChamadaRecebida } = await importar();
  render(<ChamadaRecebida ativa caminhoAtual="/conexoes" canalEventos={CANAL} />);

  expect(await screen.findByRole("complementary", { name: "Incoming call" })).toBeVisible();
  expect(nomesDosBotoes()).toEqual(["Open conversation", "Decline"]);
  esperarSemPortugues();
});
