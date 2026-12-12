import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ComponentType } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { EstadoNaFila } from "../../api/fila";
import type { MeuPerfil } from "../../api/perfil";
import { importarEmIngles, portuguesEm, textosDe } from "../../teste/emIngles";
import { canalDaConexao } from "../../teste/conexao";
import { prepararRespostas } from "../../teste/respostasFalsas";
import { portuguesNaTela, textosIguais } from "../../teste/telaEmIngles";
import * as textosEmPortugues from "./textos";

vi.mock("../../notificacao/avisos", () => ({
  ativarAvisos: () => Promise.resolve("negado"),
  situacaoDosAvisos: () => Promise.resolve("inativos"),
}));

const PERFIL: MeuPerfil = {
  versao: 3,
  apelido: "Lua",
  pronomes: null,
  descricaoPronomes: null,
  intencoes: ["NAMORO"],
  bio: "",
  pausada: false,
  prontoParaFila: true,
  pendencias: [],
  foto: { aprovada: null, pendente: null, recusadaEm: null },
};
const LOCALIZACAO = { consentida: false, atualizadaEm: null };
const MOVIMENTO = { esperaTipicaMinutos: 4, horasDePico: [0, 12, 21] };
const ESPERANDO: EstadoNaFila = {
  situacao: "AGUARDANDO_COMPATIVEL",
  desde: new Date(Date.now() - 125_000).toISOString(),
  posicao: null,
  estimativaMinutos: null,
  encontroId: null,
  cenario: null,
};
const ATIVA = { estado: "ATIVA", cadastroConcluido: true, verificada: true };

/** Abre a tela com o que o loader da rota entregaria e o que ele deixaria no cache. */
async function abrir(Tela: ComponentType, dados: unknown, caminho = "/", cache: [string[], unknown][] = []) {
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  for (const [chave, valor] of cache) {
    cliente.setQueryData(chave, valor);
  }
  const roteador = createMemoryRouter(
    [{ path: "*", loader: () => dados, HydrateFallback: () => null, Component: Tela }],
    { initialEntries: [caminho] },
  );
  await act(async () => {
    render(
      <QueryClientProvider client={cliente}>
        <RouterProvider router={roteador} />
      </QueryClientProvider>,
    );
    await Promise.resolve();
  });
  await screen.findAllByRole("heading", { level: 1 });
  return userEvent.setup();
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("encontrar em inglês", () => {
  it("catalogoTraduzido", async () => {
    const textos = await importarEmIngles(() => import("./textos"));

    expect(textosDe(textos).flatMap((texto) => portuguesEm(texto, ["Brasília"]))).toEqual([]);
    expect(textosIguais(textosEmPortugues, textos)).toEqual([]);
  });

  it("nomeDoCenario", async () => {
    const { nomeDoCenario } = await importarEmIngles(() => import("./textos"));

    expect(nomeDoCenario("terraco", "O Terraço Estrelado")).toBe("The Starlit Terrace");
    expect(nomeDoCenario("praia", "O Pôr do Sol Vermelho")).toBe("The Red Sunset");
    expect(nomeDoCenario("novo", "Cenário novo")).toBe("Cenário novo");
    expect(textosEmPortugues.nomeDoCenario("praia", "O Pôr do Sol Vermelho")).toBe("O Pôr do Sol Vermelho");
  });

  it("movimentoDaFila", async () => {
    const { textoDaEsperaTipica, textoDasHorasDePico, textoDaVaga, textoDoTempoNaFila } = await importarEmIngles(
      () => import("./liquidez"),
    );
    // O Intl separa a hora do AM/PM com um espaço estreito.
    const horas = (lista: number[]) => textoDasHorasDePico(lista)?.replace(/\s/g, " ");

    expect(horas([])).toBeUndefined();
    expect(horas([0])).toBe("Busiest times (Brasília time): 12 AM.");
    expect(horas([1, 13])).toBe("Busiest times (Brasília time): 1 AM and 1 PM.");
    expect(horas([19, 20, 21])).toBe("Busiest times (Brasília time): 7 PM, 8 PM, and 9 PM.");
    expect(textoDaEsperaTipica(0)).toBe("Typical wait right now: less than 1 min.");
    expect(textoDaVaga(3, 9)).toBe(
      "All hangouts are full right now. You're number 3 in the queue. Estimated wait: about 9 min.",
    );
    expect(textoDaVaga(1, null)).toBe("All hangouts are full right now. You're number 1 in the queue.");
    expect(textoDoTempoNaFila(30)).toBe("You've been in the queue for less than 1 min.");
    expect(textoDoTempoNaFila(125)).toBe("You've been in the queue for 2 min.");
  });

  it("encontrar", async () => {
    prepararRespostas({
      "GET /api/conexoes": { status: 200, corpo: [] },
      "POST /api/fila": { status: 409, corpo: { codigo: "JA_EM_ENCONTRO", mensagem: "" } },
    });
    const { Encontrar } = await importarEmIngles(() => import("./Encontrar"));
    const { canal } = canalDaConexao();
    const Tela = () => <Encontrar canalEventos={canal} />;
    const comuns = { fila: null, movimento: MOVIMENTO, localizacao: LOCALIZACAO };

    await abrir(Tela, { ...comuns, perfil: { ...PERFIL, pausada: true } }, "/?aviso=denuncia");
    await abrir(Tela, { ...comuns, perfil: { ...PERFIL, pendencias: ["PERFIL"] } }, "/?aviso=bloqueio");
    await abrir(Tela, { ...comuns, perfil: { ...PERFIL, pendencias: ["DADOS_DE_NAMORO"] } });
    await abrir(Tela, { ...comuns, perfil: PERFIL, fila: ESPERANDO });
    const usuario = await abrir(Tela, { ...comuns, perfil: PERFIL });

    expect(screen.getByText("Report sent.")).toBeInTheDocument();
    expect(screen.getByText("Person blocked.")).toBeInTheDocument();
    const botao = screen.getAllByRole("button", { name: "Join the queue" }).at(-1);
    await usuario.click(botao ?? document.body);
    expect(await screen.findByRole("link", { name: "Back to the hangout" })).toBeInTheDocument();
    expect(portuguesNaTela(["Brasília"])).toEqual([]);
  });

  it("fila", async () => {
    const { Fila } = await importarEmIngles(() => import("./Fila"));
    const { canal } = canalDaConexao();
    const Tela = () => <Fila canal={canal} />;
    const comuns = { movimento: MOVIMENTO, localizacao: LOCALIZACAO };

    const usuario = await abrir(Tela, { ...comuns, fila: ESPERANDO });
    await usuario.click(await screen.findByRole("button", { name: "Turn on notifications" }));
    expect(await screen.findByText(/Allow notifications from Duora/)).toBeInTheDocument();
    await abrir(Tela, { ...comuns, fila: { ...ESPERANDO, situacao: "AGUARDANDO_VAGA", posicao: 3 } });
    await abrir(Tela, { ...comuns, fila: null });

    expect(screen.getByRole("button", { name: "Join the queue again" })).toBeInTheDocument();
    expect(screen.getAllByRole("status", { name: "Queue status" })).toHaveLength(3);
    expect(portuguesNaTela()).toEqual([]);
  });

  it("criarConvite", async () => {
    prepararRespostas({ "POST /api/encontros/privados": { status: 401, corpo: { codigo: "X", mensagem: "" } } });
    const { CriarConvite } = await importarEmIngles(() => import("./CriarConvite"));
    const terraco = { id: "terraco", nome: "O Terraço Estrelado" };
    const praia = { id: "praia", nome: "O Pôr do Sol Vermelho" };

    await abrir(CriarConvite, null, "/", [[["encontros", "cenarios"], [terraco]]]);
    expect(screen.getByText("Scene: The Starlit Terrace.")).toBeInTheDocument();
    const usuario = await abrir(CriarConvite, null, "/", [
      [
        ["encontros", "cenarios"],
        [terraco, praia],
      ],
    ]);
    expect(screen.getByRole("radio", { name: "The Red Sunset" })).toBeInTheDocument();
    await usuario.click(screen.getAllByRole("button", { name: "Create invite" }).at(-1) ?? document.body);

    expect(await screen.findByRole("link", { name: "Sign in again" })).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
  });

  it("entrarPorConvite", async () => {
    prepararRespostas({ "POST /api/encontros/privados/entrar": { status: 401, corpo: { codigo: "X", mensagem: "" } } });
    const { EntrarPorConvite } = await importarEmIngles(() => import("./EntrarPorConvite"));

    await abrir(EntrarPorConvite, { conta: ATIVA, convite: null });
    await abrir(EntrarPorConvite, { conta: null, convite: "tok" });
    await abrir(EntrarPorConvite, { conta: { ...ATIVA, estado: "PENDENTE" }, convite: "tok" });
    const usuario = await abrir(EntrarPorConvite, { conta: ATIVA, convite: "tok" });
    await usuario.click(screen.getByRole("button", { name: "Join the hangout" }));

    expect(await screen.findByRole("link", { name: "Sign in again" })).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
  });

  it("decisaoSemApelido", async () => {
    vi.doMock("../../conexao/DecisaoTela", () => ({
      DecisaoTela: ({ apelido }: { apelido: string }) => <h1>{apelido}</h1>,
    }));
    const { DecisaoPagina } = await importarEmIngles(() => import("./DecisaoPagina"));

    await abrir(DecisaoPagina, {});

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("this person");
    vi.doUnmock("../../conexao/DecisaoTela");
  });
});
