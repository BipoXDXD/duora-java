import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createRef } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Visao } from "../dominio/visao";
import type { AcoesDaSessao } from "../sessao/sessao";
import type { EstadoDaSessao } from "../sessao/tipos";
import { cenarioDaPraia } from "../teste/cenarioDaPraia";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import { cenarioEmIngles } from "../teste/cenarioEmIngles";
import { importarEmIngles, portuguesEm, textosDe } from "../teste/emIngles";
import { stubarFetch } from "../teste/fetchFalso";
import { textosVisiveis } from "../teste/textosVisiveis";
import type { ApiTurnstile, OpcoesDoWidget } from "./Turnstile";

const TERRACO = cenarioEmIngles(cenarioDoTerraco());
const PRAIA = cenarioEmIngles(cenarioDaPraia());
const nada = () => undefined;
const nadaAEsperar = () => Promise.resolve();

const ACOES: AcoesDaSessao = {
  escolherPeca: nadaAEsperar,
  moverPara: nadaAEsperar,
  retirar: nadaAEsperar,
  confirmar: nadaAEsperar,
  pedirAjuste: nadaAEsperar,
  recusarAjuste: nadaAEsperar,
  tocarAbertura: nadaAEsperar,
  pedirEncerramento: nadaAEsperar,
  responderEncerramento: nadaAEsperar,
  encerrar: nadaAEsperar,
  criarOutro: nada,
  tentarDeNovo: nada,
  enviarApelido: nadaAEsperar,
  limparErroApelido: nada,
  continuarNoTerraco: nada,
};

const COMUM = {
  enviando: null,
  cenaVazia: false,
  confirmandoSaida: false,
  somLigado: false,
  momento: "crepusculo",
  ladoTelescopio: null,
} as const;

function visao(mudancas: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: { assento: "B", nome: "Bruno", conectado: false },
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: "C1", lugaresPermitidos: [], bloqueio: null },
      { peca: "manta", assento: "A", lugar: "L1", lugaresPermitidos: [], bloqueio: null },
      { peca: "radio", assento: "A", lugar: null, lugaresPermitidos: [], bloqueio: null },
      { peca: "banco", assento: "B", lugar: null },
    ],
    prontos: { voce: true, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 0 },
    sinal: { peca: "manta", deAssento: "B", lugar: "L2" },
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
    ...mudancas,
  };
}

const REVELADA = visao({
  fase: "REVELADO",
  sinal: null,
  resultado: { secundariaA: "manta", secundariaB: "lanterna", ladoTelescopio: "esquerdo" },
});

function montagem(daVisao: Visao): EstadoDaSessao {
  return {
    ...COMUM,
    tela: "montagem",
    visao: daVisao,
    selecionada: "manta",
    sugerindo: null,
    destaques: [],
    instrucao: "",
  };
}

/** As telas e o provedor do cenário vêm da mesma importação: o contexto precisa ser o mesmo módulo. */
async function importarTelas() {
  return importarEmIngles(async () => ({
    ...(await import("../teste/comCenario")),
    ...(await import("../dominio/mensagens")),
    ...(await import("../dominio/ajuste")),
    ...(await import("./Painel")),
    ...(await import("./Topo")),
    ...(await import("./Entrada")),
    ...(await import("./Convite")),
    ...(await import("./Resultado")),
    ...(await import("./Inventario")),
    ...(await import("./Falta")),
    ...(await import("./Acoes")),
    ...(await import("./LinkDaConta")),
    ...(await import("./Rodape")),
    ...(await import("./ErroDeCenario")),
    ...(await import("./DialogoDeConfirmacao")),
    ...(await import("./CartaoDoPerfil")),
    ...(await import("./Turnstile")),
  }));
}

function portuguesNaTela(permitidas: readonly string[] = []): string[] {
  return portuguesEm(textosVisiveis().join("\n"), permitidas);
}

beforeEach(() => {
  stubarFetch();
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("componentes em inglês", () => {
  it("todo texto dos catálogos", async () => {
    const catalogos = await importarEmIngles(async () => [await import("./textos"), await import("./textosDaCasca")]);

    expect(portuguesEm(textosDe(catalogos).join("\n"))).toEqual([]);
  });

  it.each<[caso: string, estado: EstadoDaSessao]>([
    ["carregando", { ...COMUM, tela: "carregando" }],
    ["entrada", { ...COMUM, tela: "entrada", comConvite: false, trocaDeSala: false, erroApelido: "", apelido: "" }],
    [
      "entrada com convite e troca",
      { ...COMUM, tela: "entrada", comConvite: true, trocaDeSala: true, erroApelido: "", apelido: "Ana" },
    ],
    [
      "entrada em envio",
      {
        ...COMUM,
        tela: "entrada",
        comConvite: true,
        trocaDeSala: false,
        erroApelido: "",
        apelido: "Ana",
        enviando: "entrada",
      },
    ],
    [
      "convite",
      { ...COMUM, tela: "convite", visao: visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }) },
    ],
    [
      "convite privado",
      {
        ...COMUM,
        tela: "convite",
        visao: visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc", encontroId: "e1" }),
      },
    ],
    ["encerrado", { ...COMUM, tela: "encerrado", titulo: "Terrace closed", texto: "No one joined." }],
  ])("painel: %s", async (_caso, estado) => {
    const { Painel, renderComCenario } = await importarTelas();

    renderComCenario(
      <Painel estado={estado} refAviso={createRef()} acoes={ACOES} aoCopiarConvite={nada} aoAlternarSom={nada} />,
      TERRACO,
    );

    await screen.findByRole("main");
    expect(portuguesNaTela()).toEqual([]);
  });

  it.each<[caso: string, estado: EstadoDaSessao]>([
    ["peças e sugestão", montagem(visao())],
    ["sem a outra pessoa", montagem(visao({ parceiro: null, pecas: visao().pecas.slice(0, 3) }))],
    ["em envio", { ...montagem(visao()), enviando: "pronto", somLigado: true }],
    ["retirando", { ...montagem(visao()), enviando: "retirar" }],
    ["noite revelada", montagem(REVELADA)],
    ["pedido meu", montagem({ ...REVELADA, ajuste: { deAssento: "A" } })],
    ["pedido do outro", montagem({ ...REVELADA, ajuste: { deAssento: "B" } })],
    ["recusando", { ...montagem({ ...REVELADA, ajuste: { deAssento: "B" } }), enviando: "recusar-ajuste" }],
  ])("montagem: %s", async (_caso, estado) => {
    const telas = await importarTelas();
    if (estado.tela !== "montagem") {
      throw new Error("o caso precisa ser da montagem");
    }
    // Os textos de dominio/ têm o teste deles.
    const doDominio = [telas.textoMotivoConfirmacao(estado.visao, PRAIA), telas.textoDoPedido(estado.visao)];

    for (const cenario of [TERRACO, PRAIA]) {
      telas.renderComCenario(
        <telas.Painel
          estado={estado}
          refAviso={createRef()}
          acoes={ACOES}
          aoCopiarConvite={nada}
          aoAlternarSom={nada}
        />,
        // As peças e os lugares da visão são do terraço; da praia bastam o id e os textos.
        { ...TERRACO, id: cenario.id, textos: cenario.textos },
      );
      expect(portuguesNaTela(doDominio.filter((texto) => texto !== ""))).toEqual([]);
      cleanup();
    }
  });

  it("o painel diz em qual cenário está", async () => {
    const { Painel, renderComCenario } = await importarTelas();
    const tela = (
      <Painel
        estado={{ ...COMUM, tela: "carregando" }}
        refAviso={createRef()}
        acoes={ACOES}
        aoCopiarConvite={nada}
        aoAlternarSom={nada}
      />
    );

    renderComCenario(tela, TERRACO);
    expect(screen.getByRole("main", { name: "Terrace panel" })).toBeInTheDocument();
    cleanup();
    renderComCenario(tela, PRAIA);
    expect(screen.getByRole("main", { name: "Beach panel" })).toBeInTheDocument();
  });

  it("na conta, o pedido para encerrar", async () => {
    const { Painel, renderComCenario } = await importarTelas();
    const painel = (estado: EstadoDaSessao) => (
      <Painel
        estado={estado}
        acesso="conta"
        mostrarCabecalho={false}
        refAviso={createRef()}
        acoes={ACOES}
        aoCopiarConvite={nada}
        aoAlternarSom={nada}
      />
    );

    const { rerender } = renderComCenario(painel(montagem(visao())), TERRACO);
    expect(screen.getByRole("button", { name: "Ask to end" })).toBeInTheDocument();
    rerender(painel({ ...montagem(visao()), enviando: "pedir-encerramento" }));
    expect(screen.getAllByRole("button", { name: "Sending…" })).not.toEqual([]);
  });

  it("o que falta diz de quem é cada peça", async () => {
    const { linhasDaFalta } = await importarTelas();

    expect(linhasDaFalta(TERRACO, visao()).map(([texto]) => texto)).toEqual([
      "Blanket in the center",
      "Blanket in the center (Bruno)",
      "Your second item",
      "Bruno's second item",
    ]);
    const sozinha = visao({ parceiro: null, pecas: visao().pecas.slice(0, 3) });
    expect(linhasDaFalta(TERRACO, sozinha).map(([texto]) => texto)).toEqual([
      "Blanket in the center",
      "Center item in the center (the other person)",
      "Your second item",
      "The other person's second item",
    ]);
  });

  it("a troca de peça e a sugestão saem em frases inteiras", async () => {
    const { Inventario, renderComCenario } = await importarTelas();

    renderComCenario(<Inventario visao={visao()} selecionada={null} enviando={null} acoes={ACOES} />, TERRACO);

    expect(screen.getByText("Swaps the blanket for the blanket")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Move the blanket to the front left" })).toBeInTheDocument();
  });

  it("na tela cheia, o botão mostra o painel", async () => {
    const { Resultado, renderComCenario } = await importarTelas();

    renderComCenario(
      <Resultado visao={REVELADA} enviando={null} acoes={ACOES} telaCheia aoVerPainel={nada} aoVerCeu={nada} />,
      TERRACO,
    );

    expect(screen.getByRole("button", { name: "Show the panel" })).toBeInTheDocument();
    expect(portuguesNaTela()).toEqual([]);
  });

  it.each([null, "Bruno"])("o topo e a confirmação de saída (parceiro: %s)", async (nomeParceiro) => {
    const { Topo, textoConfirmarSaida } = await importarTelas();
    const topo = (enviandoSaida: boolean) => (
      <Topo
        mostrarSair
        mostrarLinkDaConta={false}
        nomeParceiro={nomeParceiro}
        confirmando
        enviandoSaida={enviandoSaida}
        aoAlternarSaida={nada}
        aoContinuar={nada}
        aoEncerrar={nada}
      />
    );
    const { aviso, acao } = textoConfirmarSaida(nomeParceiro);

    const { rerender } = render(topo(false));
    expect(portuguesNaTela([aviso, acao])).toEqual([]);
    rerender(topo(true));
    expect(portuguesNaTela([aviso, acao])).toEqual([]);
  });

  it.each([
    [null, "Sign in"],
    [{ estado: "ATIVA", cadastroConcluido: true, verificada: true } as const, "My account"],
  ])("o link da conta", async (conta, nome) => {
    const { LinkDaConta } = await importarTelas();

    render(<LinkDaConta obter={() => Promise.resolve(conta)} />);

    expect(await screen.findByRole("link", { name: nome })).toBeInTheDocument();
  });

  it("o rodapé inteiro, com o contato", async () => {
    const { Rodape } = await importarTelas();

    render(<Rodape obterContato={() => Promise.resolve("oi@exemplo.com")} />);

    expect(await screen.findByRole("link", { name: "Contact" })).toHaveAttribute("href", "mailto:oi@exemplo.com");
    expect(portuguesNaTela()).toEqual([]);
  });

  it("o cenário que não carrega", async () => {
    const { ErroDeCenario, textoConfirmarSaida } = await importarTelas();

    render(<ErroDeCenario />);

    expect(screen.getByRole("alert")).toHaveTextContent("We couldn't load the scene. Reload the page.");
    const { aviso, acao } = textoConfirmarSaida(null);
    expect(portuguesNaTela([aviso, acao])).toEqual([]);
  });

  it("o diálogo e o cartão do perfil, com o apelido intacto", async () => {
    const { DialogoDeConfirmacao, CartaoDoPerfil } = await importarTelas();
    const perfil = { apelido: "João", pronomes: null, foto: null, verificado: true };

    render(
      <>
        <DialogoDeConfirmacao
          aberto
          titulo="Delete?"
          texto="Gone."
          acao="Delete"
          aoConfirmar={nada}
          aoCancelar={nada}
          enviando={false}
        />
        <CartaoDoPerfil perfil={perfil} />
        <CartaoDoPerfil perfil={{ ...perfil, foto: "/f.jpg" }} />
      </>,
    );

    expect(screen.getByRole("img", { name: "Photo of João" })).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "No photo" })).toBeInTheDocument();
    expect(portuguesNaTela(["João"])).toEqual([]);
  });

  it.each([true, false])("o aviso de convite copiado (toque: %s)", async (ehToque) => {
    const { Convite } = await importarTelas();
    const aoCopiar = vi.fn<(aviso: string) => void>();
    const pessoa = userEvent.setup();
    render(<Convite link="https://duora.test/#convite=abc" aoCopiar={aoCopiar} ehToque={ehToque} />);

    await pessoa.click(screen.getByRole("button", { name: "Copy invite" }));
    vi.spyOn(navigator.clipboard, "writeText").mockRejectedValue(new Error("sem permissão"));
    await pessoa.click(screen.getByRole("button", { name: "Copy invite" }));

    await vi.waitFor(() => {
      expect(aoCopiar).toHaveBeenCalledTimes(2);
    });
    expect(portuguesEm(aoCopiar.mock.calls.flat().join("\n"))).toEqual([]);
    expect(portuguesNaTela()).toEqual([]);
  });

  it("o Turnstile fala o idioma da página", async () => {
    const { Turnstile } = await importarTelas();
    const desenhar = vi.fn((_elemento: HTMLElement, _opcoes: OpcoesDoWidget) => "widget-1");
    const api: ApiTurnstile = { render: desenhar, reset: nada, remove: nada };

    render(
      <Turnstile
        chaveDoSite="chave"
        aoObterToken={nada}
        aoExpirar={nada}
        aoFalhar={nada}
        carregar={() => Promise.resolve(api)}
      />,
    );

    await vi.waitFor(() => {
      expect(desenhar).toHaveBeenCalledOnce();
    });
    expect(desenhar.mock.calls[0]?.[1].language).toBe("en");
  });
});
