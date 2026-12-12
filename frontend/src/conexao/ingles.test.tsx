import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ConexaoResumo } from "../api/conexoes";
import { ambienteDaConexao, canalDaConexao, CONEXAO_ID, mensagemDaConexao, PERFIL_DA_CONEXAO } from "../teste/conexao";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import { EM_VOO, prepararRespostas, SEM_REDE } from "../teste/respostasFalsas";
import { portuguesNaTela, textosIguais } from "../teste/telaEmIngles";
import * as textosEmPortugues from "./textos";

// A voz e o feedback têm os próprios testes em inglês, nas pastas deles.
vi.mock("../voz/PainelDeVoz", () => ({ PainelDeVoz: () => null }));
vi.mock("../piloto/FeedbackTela", () => ({ FeedbackTela: () => null }));
vi.mock("../encontro/AvisoDeSaida", () => ({ AvisoDeSaida: () => null }));

const API = "/api/conexoes";
const DESTA = `${API}/${CONEXAO_ID}`;
const ENCONTRO = "22222222-2222-4222-8222-222222222222";
const FRASE = "Olá! Você já voltou da praia?";
const DADOS_DA_PESSOA = [FRASE, PERFIL_DA_CONEXAO.bio];
const ok = (corpo: unknown) => ({ status: 200, corpo });

const RESUMO: ConexaoResumo = {
  id: CONEXAO_ID,
  apelido: "Lua",
  fotoUrl: null,
  naoLidas: 0,
  ultimaMensagemEm: null,
  ultimaMensagem: null,
  oculta: false,
  avisos: true,
  lembrete: null,
};
const CONVITE = { ...mensagemDaConexao(4), tipo: "CONVITE", segmentos: [], encontroId: ENCONTRO };
const MENSAGENS = [
  { ...mensagemDaConexao(2), segmentos: [{ tipo: "TEXTO", texto: FRASE, url: null, dominio: null }] },
  CONVITE,
  { ...CONVITE, id: mensagemDaConexao(6).id, seq: 6, minha: true },
  { ...CONVITE, id: mensagemDaConexao(8).id, seq: 8, encontroId: null },
];

/** A conversa aberta e carregada, com os pedidos trocados por `respostas`. */
async function abrirConversa(respostas: Parameters<typeof prepararRespostas>[0] = {}) {
  prepararRespostas({
    [`GET ${API}`]: ok([
      { ...RESUMO, lembrete: "SUA_VEZ", ultimaMensagemEm: new Date(Date.now() - 2.5 * 86_400_000).toISOString() },
    ]),
    [`GET ${API}?ocultas=true`]: ok([]),
    [`GET ${DESTA}/perfil`]: ok(PERFIL_DA_CONEXAO),
    [`GET ${DESTA}/mensagens`]: ok({ mensagens: MENSAGENS }),
    [`GET ${DESTA}/proximo-passo`]: ok({ cenarioSugerido: "praia", lembrete: null }),
    [`GET ${DESTA}/convites/${ENCONTRO}`]: ok({ cenario: "terraco", disponivel: true }),
    ...respostas,
  });
  const { ConversaTela } = await importarEmIngles(() => import("./ConversaTela"));
  render(<ConversaTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
    wrapper: ambienteDaConexao().wrapper,
  });
  return userEvent.setup();
}

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

describe("conexões em inglês", () => {
  it("catalogoTraduzido", async () => {
    const textos = await importarEmIngles(() => import("./textos"));

    expect(textosDe(textos).flatMap((texto) => portuguesEm(texto))).toEqual([]);
    expect(textosIguais(textosEmPortugues, textos)).toEqual([]);
  });

  it("listaComPluralELembretes", async () => {
    prepararRespostas({
      [`GET ${API}`]: ok([
        { ...RESUMO, naoLidas: 1, lembrete: "SUA_VEZ", ultimaMensagem: FRASE },
        { ...RESUMO, id: ENCONTRO, naoLidas: 2, lembrete: "PRIMEIRA_MENSAGEM" },
      ]),
      [`GET ${API}?ocultas=true`]: ok([]),
    });
    const { ConexoesTela } = await importarEmIngles(() => import("./ConexoesTela"));
    const { LinkParaConexoes } = await import("./LinkParaConexoes");
    const { canal } = canalDaConexao();
    render(
      <>
        <ConexoesTela canalEventos={canal} />
        <LinkParaConexoes eventos={canal} />
      </>,
      { wrapper: ambienteDaConexao().wrapper },
    );
    await userEvent.setup().click(screen.getByRole("button", { name: "Hidden conversations" }));

    expect(await screen.findByText("1 unread")).toBeInTheDocument();
    expect(screen.getByText("2 unread")).toBeInTheDocument();
    expect(await screen.findByText("No hidden conversations.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "My connections, 3 unread messages" })).toBeInTheDocument();
    expect(document.title).toBe("Connections | Duora");
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("listaQueNaoCarregou", async () => {
    prepararRespostas({ [`GET ${API}`]: SEM_REDE, [`GET ${API}?ocultas=true`]: SEM_REDE });
    const { ConexoesTela } = await importarEmIngles(() => import("./ConexoesTela"));
    render(<ConexoesTela canalEventos={canalDaConexao().canal} />, { wrapper: ambienteDaConexao().wrapper });
    expect(portuguesNaTela()).toEqual([]);
    await userEvent.setup().click(screen.getByRole("button", { name: "Hidden conversations" }));

    expect(await screen.findAllByRole("button", { name: "Try again" })).toHaveLength(2);
    expect(portuguesNaTela()).toEqual([]);
  });

  it("conversa", async () => {
    const usuario = await abrirConversa({ [`POST ${DESTA}/convites`]: SEM_REDE });

    expect(await screen.findByRole("heading", { level: 1, name: "Conversation with Lua" })).toBeInTheDocument();
    expect(await screen.findByText(FRASE)).toBeInTheDocument();
    expect(await screen.findByText("Invite to a hangout at The Starlit Terrace.")).toBeInTheDocument();
    expect(await screen.findByText("How about a second hangout at The Red Sunset?")).toBeInTheDocument();
    expect(await screen.findByText(/^Lua replied 2 days ago\./)).toBeInTheDocument();
    expect(screen.getByText("Invite sent.")).toBeInTheDocument();
    expect(screen.getByText("Invite unavailable.")).toBeInTheDocument();
    expect(screen.getByText("0 / 1,000")).toBeInTheDocument();

    await usuario.click(screen.getByRole("button", { name: "Conversation options" }));
    expect(screen.getByRole("switch", { name: "Notifications for this conversation" })).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Invite" }));
    expect(await screen.findByText("We couldn't send the invite. Try again.")).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Send" }));
    expect(screen.getByText("Write a message before you send it.")).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("desfazerConexao", async () => {
    const usuario = await abrirConversa({ [`DELETE ${DESTA}`]: SEM_REDE });
    await screen.findByText(FRASE);

    await usuario.click(screen.getByRole("button", { name: "Remove connection" }));
    const dialogo = screen.getByRole("dialog", { name: "Remove this connection?" });
    await usuario.click(within(dialogo).getByRole("button", { name: "Remove" }));
    expect(await screen.findByText("We couldn't remove the connection. Try again.")).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("conversaCarregandoEIndisponivel", async () => {
    await abrirConversa({ [`GET ${DESTA}/perfil`]: EM_VOO, [`GET ${DESTA}/mensagens`]: EM_VOO });
    expect(screen.getByText("Loading messages…")).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);

    await abrirConversa({ [`GET ${DESTA}/perfil`]: { status: 404, corpo: { codigo: "X", mensagem: "" } } });
    expect(await screen.findByRole("heading", { level: 1, name: "Connection unavailable" })).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("perfilDaConexao", async () => {
    prepararRespostas({
      [`GET ${DESTA}/perfil`]: [
        ok({ ...PERFIL_DA_CONEXAO, pronomes: "they/them", intencao: ["AMIZADE", "NAMORO"] }),
        SEM_REDE,
        { status: 404, corpo: { codigo: "X", mensagem: "" } },
      ],
    });
    const { PerfilDaConexaoTela } = await importarEmIngles(() => import("./PerfilDaConexaoTela"));
    const abrir = () =>
      render(<PerfilDaConexaoTela conexaoId={CONEXAO_ID} canalEventos={canalDaConexao().canal} />, {
        wrapper: ambienteDaConexao().wrapper,
      });

    abrir();
    expect(portuguesNaTela()).toEqual([]);
    expect(await screen.findByText("28 years old")).toBeInTheDocument();
    expect(screen.getByText("Friendship · Dating")).toBeInTheDocument();
    abrir();
    expect(await screen.findByRole("button", { name: "Try again" })).toBeInTheDocument();
    abrir();
    expect(await screen.findByRole("heading", { name: "Profile unavailable" })).toBeInTheDocument();
    expect(portuguesNaTela(DADOS_DA_PESSOA)).toEqual([]);
  });

  it("lembreteContaOsDias", async () => {
    const { LEMBRETE } = await importarEmIngles(() => import("./textos"));

    expect([0, 1, 2].map((dias) => LEMBRETE.respondeu("Lua", dias))).toEqual([
      "Lua replied less than a day ago.",
      "Lua replied 1 day ago.",
      "Lua replied 2 days ago.",
    ]);
    expect(textosEmPortugues.LEMBRETE.respondeu("Lua", 0)).toBe("Lua respondeu há 0 dias.");
  });

  it("decisao", async () => {
    prepararRespostas({
      [`POST /api/encontros/${ENCONTRO}/decisao`]: [SEM_REDE, ok({ registrada: true })],
      [`GET /api/encontros/${ENCONTRO}/feedback`]: EM_VOO,
    });
    const { DecisaoTela } = await importarEmIngles(() => import("./DecisaoTela"));
    const eventos = canalDaConexao();
    render(
      <DecisaoTela
        encontroId={ENCONTRO}
        apelido="Lua"
        inicial={{ minhaResposta: null, prazo: "2026-12-19T12:00:00Z" }}
        canalEventos={eventos.canal}
      />,
    );
    const usuario = userEvent.setup();

    expect(screen.getByRole("heading", { level: 1, name: "Want to keep talking with Lua?" })).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
    await usuario.click(screen.getByRole("button", { name: "Not now" }));
    expect(await screen.findByText("We couldn't save your answer right now. Try again.")).toBeInTheDocument();
    await usuario.click(screen.getByRole("button", { name: "Yes, I want to connect" }));
    expect(await screen.findByText(/^Your answer is saved\./)).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
    act(() => {
      eventos.emitir("conexao.criada", { conexaoId: CONEXAO_ID, apelido: "Lua", fotoBorradaUrl: null });
    });
    expect(screen.getByRole("heading", { level: 1, name: "You two are connected." })).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
  });
});
