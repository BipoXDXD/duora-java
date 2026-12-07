import { afterEach, describe, expect, expectTypeOf, it, vi } from "vitest";
import { type Api, ErroApi, type Resposta } from "../api/cliente";
import type { GanchosDoPolling, Polling } from "../api/polling";
import type { Visao, VisaoPeca } from "../dominio/visao";
import { cenarioDoTerraco } from "../teste/cenarioDoTerraco";
import type { Aviso } from "./aviso";
import { type Agendar, DURACAO_DESTAQUE_MS } from "./destaques";
import { criarSessao, type EstadoDaTela } from "./sessao";

const BRUNO = { assento: "B", nome: "Bruno", conectado: true } as const;
const BANCO_EM_C2: VisaoPeca = { peca: "banco", assento: "B", lugar: "C2", destinosSugeriveis: ["C1"] };
const LANTERNA_EM_R2: VisaoPeca = {
  peca: "lanterna",
  assento: "B",
  lugar: "R2",
  destinosSugeriveis: ["L1", "L2", "R1"],
};

function visao(mudancas: Partial<Visao> = {}): Visao {
  return {
    fase: "MONTANDO",
    versao: 3,
    voce: { assento: "A", nome: "Ana" },
    parceiro: BRUNO,
    convite: null,
    pecas: [
      { peca: "telescopio", assento: "A", lugar: null, lugaresPermitidos: ["C1", "C2"], bloqueio: null },
      { peca: "manta", assento: "A", lugar: null, lugaresPermitidos: ["L1"], bloqueio: null },
      { peca: "banco", assento: "B", lugar: null },
    ],
    prontos: { voce: false, parceiro: false },
    confirmacao: { podeConfirmar: false, faltam: 4 },
    sinal: null,
    resultado: null,
    ajuste: null,
    abertura: null,
    conviteDaSala: "resumo-da-sala",
    ...mudancas,
  };
}

/** Bruno no assento B, com a sugestão de Ana para a lanterna dele ir ao R1. */
function visaoDeBrunoComSinal(mudancas: Partial<Visao> = {}): Visao {
  return visao({
    versao: 4,
    voce: { assento: "B", nome: "Bruno" },
    parceiro: { assento: "A", nome: "Ana", conectado: true },
    pecas: [{ peca: "lanterna", assento: "B", lugar: "R2", lugaresPermitidos: ["L1", "R1"], bloqueio: null }],
    sinal: { peca: "lanterna", deAssento: "A", lugar: "R1" },
    ...mudancas,
  });
}

const resposta = (v: Visao | null, etag: string | null = '"v"'): Resposta => ({ naoMudou: false, visao: v, etag });
const pendente = () => new Promise<Resposta>(() => undefined);

/** Uma resposta que o teste resolve ou rejeita quando quiser. */
function adiada() {
  let resolver: (r: Resposta) => void = () => undefined;
  let rejeitar: (erro: unknown) => void = () => undefined;
  const promessa = new Promise<Resposta>((res, rej) => {
    resolver = res;
    rejeitar = rej;
  });
  return { promessa, resolver, rejeitar };
}

const CONVITE_PROPRIO = "Este é o convite do seu terraço. Mande para a outra pessoa.";
const JA_NESTE_TERRACO = "Você já está neste terraço.";
const CONVITE_SEM_CONFERIR =
  "Não deu para conferir este convite neste navegador. Se ele for de outro terraço, saia deste e abra o link de novo.";
/** SHA-256 de "abc" (vetor do FIPS 180-2): o conviteDaSala de uma sala com o convite "abc". */
const RESUMO_ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

const ENCERRADA_PELO_PARCEIRO = new ErroApi({ status: 410, codigo: "SALA_ENCERRADA", motivo: "SAIU" });

/** Monta a sessão com api, aviso e polling falsos; o polling devolve os ganchos para o teste agir por ele. */
function montar({
  api = {},
  acesso,
  convite = null,
  agendar,
  ehToque,
}: {
  api?: Partial<Api>;
  acesso?: "legado" | "conta";
  convite?: string | null;
  agendar?: Agendar;
  ehToque?: () => boolean;
} = {}) {
  const apiFalsa: Api = {
    criarSala: vi.fn(pendente),
    entrar: vi.fn(pendente),
    obterSala: vi.fn(pendente),
    moverPeca: vi.fn(pendente),
    sinalizar: vi.fn(pendente),
    marcarPronto: vi.fn(pendente),
    pedirAjuste: vi.fn(pendente),
    tocarAbertura: vi.fn(pendente),
    recusarAjuste: vi.fn(pendente),
    pedirEncerramento: vi.fn(pendente),
    responderEncerramento: vi.fn(pendente),
    sair: vi.fn(pendente),
    ...api,
  };
  const aviso = { avisar: vi.fn<Aviso["avisar"]>(), avisarComDetalhe: vi.fn<Aviso["avisarComDetalhe"]>() };
  const polling = {
    iniciar: vi.fn<Polling["iniciar"]>(),
    parar: vi.fn<Polling["parar"]>(),
    consultarAgora: vi.fn<Polling["consultarAgora"]>(),
    aceitar: vi.fn<Polling["aceitar"]>(),
  };
  let ganchos: GanchosDoPolling | null = null;
  const sessao = criarSessao({
    api: apiFalsa,
    ...(acesso ? { acesso } : {}),
    aviso,
    convite,
    cenario: cenarioDoTerraco(),
    ...(agendar ? { agendar } : {}),
    ...(ehToque ? { ehToque } : {}),
    criarPolling: (_api, g) => {
      ganchos = g;
      return polling;
    },
  });
  const doPolling = (): GanchosDoPolling => {
    if (ganchos === null) {
      throw new Error("polling não foi criado");
    }
    return ganchos;
  };
  return { sessao, api: apiFalsa, aviso, polling, doPolling };
}

/** Sessão iniciada que já recebeu a visão pelo polling. */
function naSala(v: Visao = visao(), opcoes: Parameters<typeof montar>[0] = {}) {
  const m = montar(opcoes);
  m.sessao.iniciar();
  m.doPolling().aoReceber(v);
  m.aviso.avisar.mockClear();
  return m;
}

/** Agenda falsa: o teste avança o tempo e vê quais tarefas seguem pendentes. */
function agendaFalsa() {
  let agora = 0;
  const tarefas: { quando: number; acao: () => void; ativa: boolean }[] = [];
  const agendar: Agendar = (acao, ms) => {
    const tarefa = { quando: agora + ms, acao, ativa: true };
    tarefas.push(tarefa);
    return () => {
      tarefa.ativa = false;
    };
  };
  return {
    agendar,
    avancar(ms: number) {
      agora += ms;
      for (const tarefa of tarefas) {
        if (tarefa.ativa && tarefa.quando <= agora) {
          tarefa.ativa = false;
          tarefa.acao();
        }
      }
    },
    pendentes: () => tarefas.filter((t) => t.ativa).length,
  };
}

/** A visão com o banco de Bruno no lugar dado. */
function comBancoEm(lugar: string, mudancas: Partial<Visao> = {}): Visao {
  const base = visao(mudancas);
  return { ...base, pecas: base.pecas.map((p) => (p.peca === "banco" ? { ...p, lugar } : p)) };
}

const destaquesDe = (estado: EstadoDaTela): readonly string[] =>
  estado.tela === "montagem" ? estado.destaques : ["fora da montagem"];

describe("criarSessao", () => {
  it("começa carregando e inicia o polling", () => {
    const { sessao, polling } = montar();

    sessao.iniciar();

    expect(sessao.obter()).toMatchObject({ tela: "carregando", enviando: null, momento: "crepusculo" });
    expect(polling.iniciar).toHaveBeenCalledOnce();
  });

  it("semAssentoMostraEntrada", () => {
    const { sessao, doPolling, aviso } = montar();
    sessao.iniciar();

    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);

    expect(sessao.obter()).toMatchObject({ tela: "entrada", comConvite: false, erroApelido: "" });
    expect(aviso.avisar).toHaveBeenCalledWith("");
  });

  it("a visão em MONTANDO mostra a montagem com a instrução", () => {
    const { sessao } = naSala();

    expect(sessao.obter()).toMatchObject({
      tela: "montagem",
      selecionada: null,
      instrucao: "Escolha uma das suas peças e depois um lugar no terraço.",
    });
  });

  it("tocarAberturaEnviaOToqueEMostraAVisaoDaResposta", async () => {
    const ativa = { ativa: true, voceTocou: false, outroTocou: false, acesa: false };
    const tocou = visao({ abertura: { ...ativa, voceTocou: true } });
    const { sessao, api } = naSala(visao({ abertura: ativa }), {
      api: { tocarAbertura: vi.fn(() => Promise.resolve(resposta(tocou))) },
    });

    await sessao.tocarAbertura();

    expect(api.tocarAbertura).toHaveBeenCalledOnce();
    expect(sessao.obter()).toMatchObject({ tela: "montagem", visao: tocou, instrucao: "", enviando: null });
  });

  describe("ajuste combinado", () => {
    const RESULTADO = { secundariaA: "manta", secundariaB: "lanterna", ladoTelescopio: "esquerda" };
    const noite = (ajuste: Visao["ajuste"] = null) => visao({ fase: "REVELADO", resultado: RESULTADO, ajuste });

    it("pedirAjusteChamaAApi", async () => {
      const { sessao, api, aviso } = naSala(noite(), {
        api: { pedirAjuste: vi.fn(() => Promise.resolve(resposta(noite({ deAssento: "A" })))) },
      });

      await sessao.pedirAjuste();

      expect(api.pedirAjuste).toHaveBeenCalledOnce();
      expect(sessao.obter()).toMatchObject({ momento: "noite", enviando: null });
      expect(aviso.avisar).toHaveBeenLastCalledWith("Pedido enviado. Esperando Bruno aceitar.");
    });

    it("pedidoCruzadoVoltaAMontagemComTextoDeAceite", async () => {
      const { sessao, aviso } = naSala(noite(), {
        api: { pedirAjuste: vi.fn(() => Promise.resolve(resposta(visao({ versao: 4 })))) },
      });

      await sessao.pedirAjuste();

      expect(sessao.obter()).toMatchObject({ tela: "montagem", momento: "crepusculo" });
      expect(aviso.avisar).toHaveBeenLastCalledWith("De volta à montagem. As confirmações foram zeradas.");
    });

    it("recusarAjusteDoOutroMantemANoite", async () => {
      const { sessao, api, aviso } = naSala(noite({ deAssento: "B" }), {
        api: { recusarAjuste: vi.fn(() => Promise.resolve(resposta(noite()))) },
      });

      await sessao.recusarAjuste();

      expect(api.recusarAjuste).toHaveBeenCalledOnce();
      expect(sessao.obter()).toMatchObject({ momento: "noite", enviando: null });
      expect(aviso.avisar).toHaveBeenLastCalledWith("Tudo bem, a noite fica como está.");
    });

    it("cancelarOProprioPedidoAvisaQueCancelou", async () => {
      const { sessao, aviso } = naSala(noite({ deAssento: "A" }), {
        api: { recusarAjuste: vi.fn(() => Promise.resolve(resposta(noite()))) },
      });

      await sessao.recusarAjuste();

      expect(aviso.avisar).toHaveBeenLastCalledWith("Pedido cancelado.");
    });

    it("aceiteProprioQueOPollingTrazAntesDaRespostaNaoViraNovidadeDoParceiro", async () => {
      const resposta_ = adiada();
      const { sessao, doPolling, aviso } = naSala(noite({ deAssento: "B" }), {
        api: { pedirAjuste: vi.fn(() => resposta_.promessa) },
      });
      const envio = sessao.pedirAjuste();

      doPolling().aoReceber(visao({ versao: 4 }));
      resposta_.resolver(resposta(visao({ versao: 4 })));
      await envio;

      expect(aviso.avisar).not.toHaveBeenCalledWith("Bruno aceitou. De volta à montagem.");
      expect(aviso.avisar).toHaveBeenLastCalledWith("De volta à montagem. As confirmações foram zeradas.");
    });

    it("recusaPropriaQueOPollingTrazAntesDaRespostaNaoViraNovidadeDoParceiro", async () => {
      const resposta_ = adiada();
      const { sessao, doPolling, aviso } = naSala(noite({ deAssento: "B" }), {
        api: { recusarAjuste: vi.fn(() => resposta_.promessa) },
      });
      const envio = sessao.recusarAjuste();

      doPolling().aoReceber(noite());
      resposta_.resolver(resposta(noite()));
      await envio;

      expect(aviso.avisar).not.toHaveBeenCalledWith("Bruno cancelou o pedido.");
      expect(aviso.avisar).toHaveBeenLastCalledWith("Tudo bem, a noite fica como está.");
    });

    it("recusaEmEnvioMostraQualAcaoEsperaOServidor", () => {
      const { sessao } = naSala(noite({ deAssento: "B" }));

      void sessao.recusarAjuste();

      expect(sessao.obter()).toMatchObject({ enviando: "recusar-ajuste" });
    });

    it("respostaAtrasadaDoProntoNaoApagaPedidoDeAjusteQueJaChegouPeloPolling", async () => {
      const pronto = adiada();
      const prontaParaConfirmar = visao({
        versao: 3,
        prontos: { voce: false, parceiro: true },
        confirmacao: { podeConfirmar: true, faltam: 0 },
      });
      const { sessao, doPolling, polling, aviso } = naSala(prontaParaConfirmar, {
        api: { marcarPronto: vi.fn(() => pronto.promessa) },
      });

      const envio = sessao.confirmar();
      doPolling().aoReceber(noite(null));
      doPolling().aoReceber(noite({ deAssento: "B" }));
      expect(aviso.avisar).toHaveBeenLastCalledWith("Bruno quer ajustar a composição.");

      pronto.resolver(resposta(noite(null), '"velho"'));
      await envio;

      const retrato = sessao.obter();
      expect(retrato.enviando).toBeNull();
      expect(retrato.tela).toBe("montagem");
      if (retrato.tela === "montagem") {
        expect(retrato.visao.ajuste).toEqual({ deAssento: "B" });
      }
      expect(polling.aceitar).not.toHaveBeenCalledWith('"velho"');
      expect(aviso.avisar).toHaveBeenLastCalledWith("Bruno quer ajustar a composição.");
    });

    it("respostaAtrasadaDeMutacaoNaoRegrideParaVersaoAnteriorRecebidaPeloPolling", async () => {
      const movimento = adiada();
      const { sessao, doPolling, polling } = naSala(visao({ versao: 3 }), {
        api: { moverPeca: vi.fn(() => movimento.promessa) },
      });
      await sessao.escolherPeca("telescopio", true);

      const envio = sessao.escolherLugar("C1", null);
      doPolling().aoReceber(visao({ versao: 5 }));

      movimento.resolver(resposta(visao({ versao: 4 }), '"v4"'));
      await envio;

      const retrato = sessao.obter();
      expect(retrato.enviando).toBeNull();
      expect(retrato.tela).toBe("montagem");
      if (retrato.tela === "montagem") {
        expect(retrato.visao.versao).toBe(5);
      }
      expect(polling.aceitar).not.toHaveBeenCalledWith('"v4"');
    });
  });

  it("toqueRecusadoPelaAberturaAvisaParaEsperar", async () => {
    const erro = new ErroApi({ status: 409, codigo: "ABERTURA_EM_ANDAMENTO" });
    const { sessao, aviso } = naSala(visao(), { api: { moverPeca: vi.fn(() => Promise.reject(erro)) } });
    await sessao.escolherPeca("telescopio", true);

    await sessao.escolherLugar("C1", null);

    expect(aviso.avisar).toHaveBeenLastCalledWith("Espere as lanternas acenderem.", "erro");
  });

  it("a visão em AGUARDANDO_PAR mostra o convite", () => {
    const { sessao } = naSala(visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }));

    expect(sessao.obter()).toMatchObject({ tela: "convite" });
  });

  it("a visão revelada passa para a noite com o lado do telescópio", () => {
    const resultado = { secundariaA: "manta", secundariaB: "lanterna", ladoTelescopio: "esquerda" };
    const { sessao } = naSala(visao({ fase: "REVELADO", resultado }));

    expect(sessao.obter()).toMatchObject({ momento: "noite", ladoTelescopio: "esquerda" });
  });

  it("resultado sem ladoTelescopio não mostra meteoros", () => {
    const { sessao } = naSala(visao({ fase: "REVELADO", resultado: { juntos: "sim" } }));

    expect(sessao.obter()).toMatchObject({ momento: "noite", ladoTelescopio: null });
  });

  it("assinar avisa a cada mudança e obter devolve o mesmo objeto enquanto nada muda", () => {
    const { sessao, doPolling } = montar();
    const ouvinte = vi.fn();
    const cancelar = sessao.assinar(ouvinte);
    sessao.iniciar();
    const antes = sessao.obter();

    doPolling().aoReceber(visao());
    cancelar();
    doPolling().aoReceber(visao({ versao: 4 }));

    expect(sessao.obter()).toBe(sessao.obter());
    expect(sessao.obter()).not.toBe(antes);
    expect(ouvinte).toHaveBeenCalledTimes(2);
  });

  it("encerradoNaoCarregaVisao", async () => {
    const { sessao } = naSala(visao(), { api: { sair: vi.fn(() => Promise.resolve(resposta(null, null))) } });

    await sessao.encerrar();

    const estado = sessao.obter();
    expect(estado).toMatchObject({
      tela: "encerrado",
      titulo: "Você saiu do terraço",
      texto: "O encontro terminou para as duas pessoas.",
    });
    expect(estado).not.toHaveProperty("visao");
    expect(sessao.consumirFoco()).toEqual({ alvo: "titulo-encerrado" });
    expectTypeOf<Extract<EstadoDaTela, { tela: "encerrado" }>>().not.toHaveProperty("visao");
  });

  it("recusa409ComVisaoPedeFocoAposRecusa", async () => {
    const recusa = new ErroApi({ status: 409, codigo: "LUGAR_OCUPADO", visao: visao({ versao: 4 }) });
    const { sessao, aviso, polling } = naSala(visao(), {
      api: { moverPeca: vi.fn(() => Promise.reject(recusa)) },
    });
    await sessao.escolherPeca("telescopio", true);
    expect(sessao.consumirFoco()).toEqual({ alvo: "primeiro-lugar" });

    await sessao.escolherLugar("C1", null);

    expect(sessao.consumirFoco()).toEqual({ alvo: "apos-recusa", peca: "telescopio" });
    expect(sessao.consumirFoco()).toBeNull();
    expect(polling.aceitar).toHaveBeenLastCalledWith(null);
    expect(aviso.avisar).toHaveBeenLastCalledWith("Bruno acabou de usar este lugar. Escolha outro.", "erro");
  });

  it("peça colocada: a seleção some e o foco volta ao item", async () => {
    const colocada = visao({
      versao: 4,
      pecas: [{ peca: "telescopio", assento: "A", lugar: "C1", lugaresPermitidos: ["C1", "C2"], bloqueio: null }],
    });
    const { sessao, api, polling } = naSala(visao(), {
      api: { moverPeca: vi.fn(() => Promise.resolve(resposta(colocada, '"v4"'))) },
    });
    await sessao.escolherPeca("telescopio", true);
    sessao.consumirFoco();

    await sessao.escolherLugar("C1", null);

    expect(api.moverPeca).toHaveBeenCalledWith("telescopio", "C1", 3);
    expect(polling.aceitar).toHaveBeenLastCalledWith('"v4"');
    expect(sessao.obter()).toMatchObject({ tela: "montagem", selecionada: null, enviando: null });
    expect(sessao.consumirFoco()).toEqual({ alvo: "item", peca: "telescopio" });
  });

  it("lugar bloqueado só avisa", async () => {
    const { sessao, api, aviso } = naSala();
    await sessao.escolherPeca("telescopio", true);

    await sessao.escolherLugar("C1", "ocupado");

    expect(api.moverPeca).not.toHaveBeenCalled();
    expect(aviso.avisar).toHaveBeenCalledWith("Este lugar está ocupado. Escolha outro.", "erro");
  });

  it("avisoDeQuemSugereCitaODestino", async () => {
    const { sessao, aviso } = naSala(visao({ pecas: [BANCO_EM_C2] }), {
      api: { sinalizar: vi.fn(() => Promise.resolve(resposta(visao({ versao: 4 })))) },
    });

    await sessao.escolherPeca("banco", false);
    await sessao.escolherLugar("C1", null);

    expect(aviso.avisar).toHaveBeenLastCalledWith("Você sugeriu que Bruno mova o banco: centro, à esquerda.");
  });

  it("sugerirChamaSinalizarComPecaELugar", async () => {
    const { sessao, api } = naSala(visao({ pecas: [LANTERNA_EM_R2] }), {
      api: { sinalizar: vi.fn(() => Promise.resolve(resposta(visao({ versao: 4 })))) },
    });

    await sessao.escolherPeca("lanterna", false);
    expect(api.sinalizar).not.toHaveBeenCalled();
    expect(sessao.obter()).toMatchObject({
      sugerindo: "lanterna",
      instrucao: "Escolha onde a lanterna de Bruno ficaria melhor. Esc cancela.",
    });
    expect(sessao.consumirFoco()).toEqual({ alvo: "primeiro-lugar" });

    await sessao.escolherLugar("R1", null);

    expect(api.sinalizar).toHaveBeenCalledExactlyOnceWith("lanterna", "R1");
    expect(sessao.obter()).toMatchObject({ sugerindo: null });
  });

  it("tocarDeNovoNaPecaSugeridaDesligaASugestao", async () => {
    const { sessao } = naSala(visao({ pecas: [LANTERNA_EM_R2] }));
    await sessao.escolherPeca("lanterna", false);

    await sessao.escolherPeca("lanterna", false);

    expect(sessao.obter()).toMatchObject({ sugerindo: null, selecionada: null });
  });

  it("escCancelaASugestao", async () => {
    const { sessao, api } = naSala(visao({ pecas: [LANTERNA_EM_R2] }));
    await sessao.escolherPeca("lanterna", false);
    sessao.consumirFoco();

    sessao.cancelarSelecao();

    expect(sessao.obter()).toMatchObject({ sugerindo: null });
    expect(sessao.consumirFoco()).toEqual({ alvo: "peca-na-cena", peca: "lanterna" });
    expect(api.sinalizar).not.toHaveBeenCalled();
  });

  it("selecionarPropriaCancelaSugestao", async () => {
    const { sessao } = naSala(visao({ pecas: [...visao().pecas, LANTERNA_EM_R2] }));
    await sessao.escolherPeca("lanterna", false);

    await sessao.escolherPeca("telescopio", true);

    expect(sessao.obter()).toMatchObject({ sugerindo: null, selecionada: "telescopio" });
  });

  it("sugerirCancelaASelecaoPropria", async () => {
    const { sessao } = naSala(visao({ pecas: [...visao().pecas, LANTERNA_EM_R2] }));
    await sessao.escolherPeca("telescopio", true);

    await sessao.escolherPeca("lanterna", false);

    expect(sessao.obter()).toMatchObject({ sugerindo: "lanterna", selecionada: null });
  });

  it("focoVoltaAPecaDepoisDeSugerir", async () => {
    const { sessao } = naSala(visao({ pecas: [LANTERNA_EM_R2] }), {
      api: { sinalizar: vi.fn(() => Promise.resolve(resposta(visao({ versao: 4, pecas: [LANTERNA_EM_R2] })))) },
    });
    await sessao.escolherPeca("lanterna", false);
    sessao.consumirFoco();

    await sessao.escolherLugar("R1", null);

    expect(sessao.consumirFoco()).toEqual({ alvo: "peca-na-cena", peca: "lanterna" });
  });

  it("sugestaoSomeQuandoAPecaFicaSemDestino", async () => {
    const { sessao, doPolling } = naSala(visao({ pecas: [LANTERNA_EM_R2] }));
    await sessao.escolherPeca("lanterna", false);

    doPolling().aoReceber(visao({ versao: 4, pecas: [{ ...LANTERNA_EM_R2, destinosSugeriveis: [] }] }));

    expect(sessao.obter()).toMatchObject({ sugerindo: null });
  });

  it("recusaDoSinalPorLugarOcupadoMantemASugestaoComTextoProprio", async () => {
    const recusa = new ErroApi({
      status: 409,
      codigo: "LUGAR_OCUPADO",
      visao: visao({ versao: 4, pecas: [{ ...LANTERNA_EM_R2, destinosSugeriveis: ["L1", "L2"] }] }),
    });
    const { sessao, aviso } = naSala(visao({ pecas: [LANTERNA_EM_R2] }), {
      api: { sinalizar: vi.fn(() => Promise.reject(recusa)) },
    });
    await sessao.escolherPeca("lanterna", false);
    sessao.consumirFoco();

    await sessao.escolherLugar("R1", null);

    expect(sessao.obter()).toMatchObject({ sugerindo: "lanterna" });
    expect(sessao.consumirFoco()).toEqual({ alvo: "primeiro-lugar" });
    expect(aviso.avisar).toHaveBeenLastCalledWith("Este lugar não está mais livre. Escolha outro.", "erro");
  });

  it("recusaDoSinalPorPecaAlheiaDizQueAPecaESua", async () => {
    const recusa = new ErroApi({ status: 409, codigo: "PECA_ALHEIA", visao: visao({ versao: 4 }) });
    const { sessao, aviso } = naSala(visao({ pecas: [LANTERNA_EM_R2] }), {
      api: { sinalizar: vi.fn(() => Promise.reject(recusa)) },
    });
    await sessao.escolherPeca("lanterna", false);

    await sessao.escolherLugar("R1", null);

    expect(aviso.avisar).toHaveBeenLastCalledWith("Esta peça é sua. Para mover, escolha a peça em Suas peças.", "erro");
  });

  describe("sugestão que expira", () => {
    const SINAL_DE_ANA = { peca: "lanterna", deAssento: "A", lugar: "R1" } as const;

    it("quemRecebeuDeixaDeOuvirASugestaoQueExpirou", () => {
      const { doPolling, aviso } = naSala(visaoDeBrunoComSinal({ sinal: null }));
      doPolling().aoReceber(visaoDeBrunoComSinal());
      expect(aviso.avisar).toHaveBeenLastCalledWith("Ana sugeriu mover a lanterna: fundo, à direita.");

      doPolling().aoReceber(visaoDeBrunoComSinal({ versao: 5, sinal: null }));

      expect(aviso.avisar).toHaveBeenLastCalledWith("");
    });

    it("quemSugeriuDeixaDeOuvirASugestaoQueExpirou", async () => {
      const comSinal = visao({ versao: 4, pecas: [LANTERNA_EM_R2], sinal: SINAL_DE_ANA });
      const { sessao, doPolling, aviso } = naSala(visao({ pecas: [LANTERNA_EM_R2] }), {
        api: { sinalizar: vi.fn(() => Promise.resolve(resposta(comSinal))) },
      });
      await sessao.escolherPeca("lanterna", false);
      await sessao.escolherLugar("R1", null);
      expect(aviso.avisar).toHaveBeenLastCalledWith("Você sugeriu que Bruno mova a lanterna: fundo, à direita.");

      doPolling().aoReceber(visao({ versao: 5, pecas: [LANTERNA_EM_R2], sinal: null }));

      expect(aviso.avisar).toHaveBeenLastCalledWith("");
    });

    it("sugestaoRecebidaNaTrocaSaiDoAvisoDaVoltaQuandoExpira", async () => {
      const { sessao, doPolling, aviso } = naSala(visaoDeBrunoComSinal({ sinal: null }));
      await sessao.receberConvite("outra");
      doPolling().aoReceber(visaoDeBrunoComSinal());
      sessao.continuarNoTerraco();
      expect(aviso.avisar).toHaveBeenLastCalledWith(
        "De volta ao terraço com Ana. Ana sugeriu mover a lanterna: fundo, à direita.",
      );

      doPolling().aoReceber(visaoDeBrunoComSinal({ versao: 5, sinal: null }));

      expect(aviso.avisar).toHaveBeenLastCalledWith("");
    });

    it("avisoQueVeioDepoisDaSugestaoFicaQuandoElaExpira", async () => {
      const comSinal = visao({ versao: 4, pecas: [LANTERNA_EM_R2], sinal: SINAL_DE_ANA });
      const { sessao, doPolling, aviso } = naSala(visao({ pecas: [LANTERNA_EM_R2] }), {
        api: { sinalizar: vi.fn(() => Promise.resolve(resposta(comSinal))) },
      });
      await sessao.escolherPeca("lanterna", false);
      await sessao.escolherLugar("R1", null);
      await sessao.escolherLugar("C1", "ocupado");

      doPolling().aoReceber(visao({ versao: 5, pecas: [LANTERNA_EM_R2], sinal: null }));

      expect(aviso.avisar).toHaveBeenLastCalledWith("Este lugar está ocupado. Escolha outro.", "erro");
    });
  });

  it("moverParaLevaAPecaAoLugarSugerido", async () => {
    const { sessao, api } = naSala(visaoDeBrunoComSinal(), {
      api: { moverPeca: vi.fn(() => Promise.resolve(resposta(visaoDeBrunoComSinal({ versao: 5, sinal: null })))) },
    });

    await sessao.moverPara("lanterna", "R1");

    expect(api.moverPeca).toHaveBeenCalledExactlyOnceWith("lanterna", "R1", 4);
    expect(sessao.consumirFoco()).toEqual({ alvo: "item", peca: "lanterna" });
  });

  it("aceiteDepoisQueODestinoFoiOcupadoMostraAviso", async () => {
    const semSinal = visaoDeBrunoComSinal({ versao: 5, sinal: null });
    const recusa = new ErroApi({ status: 409, codigo: "LUGAR_OCUPADO", visao: semSinal });
    const { sessao, aviso } = naSala(visaoDeBrunoComSinal(), {
      api: { moverPeca: vi.fn(() => Promise.reject(recusa)) },
    });

    await sessao.moverPara("lanterna", "R1");

    expect(aviso.avisar).toHaveBeenLastCalledWith("Ana acabou de usar este lugar. Escolha outro.", "erro");
    expect(sessao.obter()).toMatchObject({ tela: "montagem", visao: { sinal: null } });
  });

  it("sinalSemDestinoSugerivelEIgnorado", async () => {
    const { sessao, api, aviso } = naSala(visao({ pecas: [{ ...BANCO_EM_C2, destinosSugeriveis: [] }] }));

    await sessao.escolherPeca("banco", false);

    expect(api.sinalizar).not.toHaveBeenCalled();
    expect(aviso.avisar).not.toHaveBeenCalled();
  });

  it("segundaAcaoDuranteEnvioEIgnorada", () => {
    const { sessao, api } = naSala(visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }));

    void sessao.confirmar();
    void sessao.confirmar();

    expect(api.marcarPronto).toHaveBeenCalledExactlyOnceWith(3, true);
    expect(sessao.obter()).toMatchObject({ enviando: "pronto", instrucao: "Enviando…" });
  });

  it("confirmarQueRevelaANoiteFalaComAsDuasPessoas", async () => {
    const { sessao, aviso } = naSala(visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), {
      api: { marcarPronto: vi.fn(() => Promise.resolve(resposta(visao({ versao: 4, fase: "REVELADO" })))) },
    });

    await sessao.confirmar();

    expect(aviso.avisar).toHaveBeenLastCalledWith("Vocês confirmaram. Olhem o céu.");
  });

  it("sairComErroDeRedeReabreOPolling", async () => {
    const { sessao, polling, aviso } = naSala(visao(), {
      api: { sair: vi.fn(() => Promise.reject(new ErroApi({ status: 0, codigo: "REDE" }))) },
    });

    await sessao.encerrar();

    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(polling.parar).toHaveBeenCalledOnce();
    expect(polling.iniciar).toHaveBeenCalledTimes(2);
    expect(aviso.avisar).toHaveBeenLastCalledWith(
      "Sem conexão com o servidor. Confira se ele está rodando e tente de novo.",
      "erro",
    );
  });

  it("conviteDoMesmoNavegadorAvisa", () => {
    const { sessao, doPolling, aviso } = montar({ convite: "abc" });
    sessao.iniciar();

    doPolling().aoReceber(visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }));

    expect(aviso.avisar).toHaveBeenCalledWith(CONVITE_PROPRIO);
    expect(sessao.obter()).toMatchObject({ tela: "convite" });
  });

  it("noToqueAInstrucaoNaoCitaEsc", async () => {
    const { sessao } = naSala(visao(), { ehToque: () => true });

    await sessao.escolherPeca("telescopio", true);

    expect(sessao.obter()).toMatchObject({
      instrucao: "Escolha onde o telescópio fica: na área de observação, no centro.",
    });
  });

  it("proprioConviteAvisaSemTrocar", async () => {
    const { sessao, api, aviso } = naSala(visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }));

    await sessao.receberConvite("abc");

    expect(aviso.avisar).toHaveBeenCalledWith(CONVITE_PROPRIO);
    expect(sessao.obter()).toMatchObject({ tela: "convite" });
    expect(api.sair).not.toHaveBeenCalled();
  });

  it("abaNovaComOProprioConviteNaMontagemNaoOfereceTroca", async () => {
    const { sessao, doPolling, api, aviso } = montar({ convite: "abc" });
    sessao.iniciar();

    doPolling().aoReceber(visao({ conviteDaSala: RESUMO_ABC }));

    await vi.waitFor(() => {
      expect(aviso.avisar).toHaveBeenCalledWith(JA_NESTE_TERRACO);
    });
    expect(sessao.obter()).toMatchObject({ tela: "montagem" });
    expect(api.sair).not.toHaveBeenCalled();
  });

  it("proprioConviteReabertoSemMemoriaDaAbaNaoOfereceTroca", async () => {
    const { sessao, api, aviso } = naSala(visao({ conviteDaSala: RESUMO_ABC }));

    await sessao.receberConvite("abc");

    expect(aviso.avisar).toHaveBeenLastCalledWith(JA_NESTE_TERRACO);
    expect(sessao.obter()).toMatchObject({ tela: "montagem" });
    expect(api.sair).not.toHaveBeenCalled();
  });

  describe("sem Web Crypto (HTTP fora de localhost)", () => {
    afterEach(() => {
      vi.unstubAllGlobals();
    });

    it("conviteQueNaoDaParaConferirNaoOfereceATrocaQueEncerraASala", async () => {
      vi.stubGlobal("crypto", {});
      const { sessao, api, aviso } = naSala(visao());

      await sessao.receberConvite("outra");

      expect(aviso.avisar).toHaveBeenLastCalledWith(CONVITE_SEM_CONFERIR);
      expect(sessao.obter()).toMatchObject({ tela: "montagem" });
      expect(api.sair).not.toHaveBeenCalled();
    });

    it("conviteDaCargaQueNaoDaParaConferirNaoOfereceATroca", async () => {
      vi.stubGlobal("crypto", { subtle: { digest: () => Promise.reject(new Error("NotSupportedError")) } });
      const { sessao, doPolling, aviso } = montar({ convite: "outra" });
      sessao.iniciar();

      doPolling().aoReceber(visao());

      await vi.waitFor(() => {
        expect(aviso.avisar).toHaveBeenCalledWith(CONVITE_SEM_CONFERIR);
      });
      expect(sessao.obter()).toMatchObject({ tela: "montagem" });
    });
  });

  it("conviteJaVistoContinuaProprioDepoisQueOParceiroEntra", async () => {
    const { sessao, doPolling, aviso } = naSala(visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }));
    doPolling().aoReceber(visao({ versao: 4 }));

    await sessao.receberConvite("abc");

    expect(aviso.avisar).toHaveBeenLastCalledWith(JA_NESTE_TERRACO);
    expect(sessao.obter()).toMatchObject({ tela: "montagem" });
  });

  it("conviteJaUsadoNestaAbaNaoSai", async () => {
    const deBruno = visao({
      voce: { assento: "B", nome: "Bruno" },
      parceiro: { assento: "A", nome: "Ana", conectado: true },
    });
    const { sessao, api, doPolling, aviso } = montar({
      convite: "xyz",
      api: { entrar: vi.fn(() => Promise.resolve(resposta(deBruno))) },
    });
    sessao.iniciar();
    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);
    await sessao.enviarApelido("Bruno");

    await sessao.receberConvite("xyz");

    expect(api.sair).not.toHaveBeenCalled();
    expect(api.entrar).toHaveBeenCalledOnce();
    expect(aviso.avisar).toHaveBeenLastCalledWith(JA_NESTE_TERRACO);
    expect(sessao.obter()).toMatchObject({ tela: "montagem" });
  });

  it("conviteDeOutraSalaMostraATrocaEOPollingNaoATira", async () => {
    const { sessao, doPolling, polling } = naSala();
    sessao.consumirFoco();

    await sessao.receberConvite("outra");
    doPolling().aoReceber(visao({ versao: 4 }));

    expect(sessao.obter()).toMatchObject({ tela: "entrada", comConvite: true, trocaDeSala: true, erroApelido: "" });
    expect(sessao.consumirFoco()).toEqual({ alvo: "apelido" });
    expect(polling.parar).not.toHaveBeenCalled();
  });

  it("conviteDeOutraSalaSaiEEntra", async () => {
    const nova = visao({ versao: 1, parceiro: { assento: "A", nome: "Carla", conectado: true } });
    const { sessao, api, aviso } = naSala(visao(), {
      api: {
        sair: vi.fn(() => Promise.resolve(resposta(null, null))),
        entrar: vi.fn(() => Promise.resolve(resposta(nova))),
      },
    });
    await sessao.receberConvite("outra");

    await sessao.enviarApelido("Ana");

    expect(api.entrar).toHaveBeenCalledWith("outra", "Ana");
    expect(vi.mocked(api.sair).mock.invocationCallOrder[0]).toBeLessThan(
      vi.mocked(api.entrar).mock.invocationCallOrder[0] ?? 0,
    );
    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(aviso.avisar).toHaveBeenLastCalledWith("Você entrou no terraço de Carla.");
  });

  it("trocaEntraMesmoSeASalaAtualJaAcabou", async () => {
    const { sessao, api } = naSala(visao(), {
      api: {
        sair: vi.fn(() => Promise.reject(ENCERRADA_PELO_PARCEIRO)),
        entrar: vi.fn(() => Promise.resolve(resposta(visao({ versao: 1 })))),
      },
    });
    await sessao.receberConvite("outra");

    await sessao.enviarApelido("Ana");

    expect(api.entrar).toHaveBeenCalledWith("outra", "Ana");
  });

  it.each([
    ["410", ENCERRADA_PELO_PARCEIRO],
    ["404", new ErroApi({ status: 404, codigo: "SALA_INEXISTENTE" })],
  ])("salaAtualQueAcabaDuranteATrocaAvisaSemErroGenerico (%s)", async (_status, erro) => {
    const { sessao, doPolling, aviso } = naSala();
    await sessao.receberConvite("outra");

    doPolling().aoFalhar(erro, null);

    expect(aviso.avisar).toHaveBeenLastCalledWith("O terraço anterior terminou. Você pode entrar no convite.");
    expect(sessao.obter()).toMatchObject({ tela: "entrada", comConvite: true, trocaDeSala: false });
  });

  it("trocaComSaidaRecusadaFicaNaTrocaEReabreOPolling", async () => {
    const { sessao, api, aviso, polling } = naSala(visao(), {
      api: { sair: vi.fn(() => Promise.reject(new ErroApi({ status: 0, codigo: "REDE" }))) },
    });
    await sessao.receberConvite("outra");

    await sessao.enviarApelido("Ana");

    expect(api.entrar).not.toHaveBeenCalled();
    expect(sessao.obter()).toMatchObject({ tela: "entrada", trocaDeSala: true, enviando: null });
    expect(polling.iniciar).toHaveBeenCalledTimes(2);
    expect(aviso.avisar).toHaveBeenLastCalledWith(expect.any(String), "erro");
  });

  it("trocaDesligaOSomQueFicariaSemControleNaTela", async () => {
    const { sessao } = naSala(visao());
    sessao.alternarSom();

    await sessao.receberConvite("outra");

    expect(sessao.obter()).toMatchObject({ tela: "entrada", trocaDeSala: true, somLigado: false });
  });

  it("duranteATrocaAsNovidadesDaSalaAntigaNaoChegamAoAviso", async () => {
    const { sessao, doPolling, aviso } = naSala(visao());
    await sessao.receberConvite("outra");
    aviso.avisar.mockClear();

    doPolling().aoReceber(visao({ versao: 4, prontos: { voce: false, parceiro: true } }));

    expect(aviso.avisar).not.toHaveBeenCalled();
    expect(sessao.obter()).toMatchObject({ tela: "entrada", trocaDeSala: true });
  });

  it("conviteProprioDuranteATrocaDesfazATroca", async () => {
    const { sessao, doPolling, aviso } = naSala(visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }));
    doPolling().aoReceber(visao({ versao: 4 }));
    await sessao.receberConvite("outra");

    await sessao.receberConvite("abc");

    expect(aviso.avisar).toHaveBeenLastCalledWith(JA_NESTE_TERRACO);
    expect(sessao.obter()).toMatchObject({ tela: "montagem" });
  });

  it("conviteRecebidoDuranteAEntradaDaTrocaEhIgnorado", async () => {
    const saida = adiada();
    const nova = visao({ versao: 1, parceiro: { assento: "A", nome: "Carla", conectado: true } });
    const { sessao, api, aviso } = naSala(visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" }), {
      api: {
        sair: vi.fn(() => saida.promessa),
        entrar: vi.fn(() => Promise.resolve(resposta(nova))),
      },
    });
    await sessao.receberConvite("outra");
    const envio = sessao.enviarApelido("Ana");

    await sessao.receberConvite("abc");

    expect(sessao.obter()).toMatchObject({ tela: "entrada", trocaDeSala: true, enviando: "entrada" });
    expect(aviso.avisar).not.toHaveBeenCalledWith(CONVITE_PROPRIO);
    saida.resolver(resposta(null, null));
    await envio;
    expect(api.entrar).toHaveBeenCalledWith("outra", "Ana");
    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
  });

  describe("apelido já dado nesta sessão (WCAG 3.3.7)", () => {
    it("aTrocaTrazOApelidoDeQuemEstaNaSala", async () => {
      const { sessao } = naSala();

      await sessao.receberConvite("outra");

      expect(sessao.obter()).toMatchObject({ tela: "entrada", trocaDeSala: true, apelido: "Ana" });
    });

    it("criarOutroDepoisDoFimTrazOApelido", () => {
      const { sessao, doPolling } = naSala();
      doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);

      sessao.criarOutro();

      expect(sessao.obter()).toMatchObject({ tela: "entrada", apelido: "Ana" });
    });

    it("primeiraEntradaVemVazia", () => {
      const { sessao, doPolling } = montar();
      sessao.iniciar();

      doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);

      expect(sessao.obter()).toMatchObject({ tela: "entrada", apelido: "" });
    });
  });

  describe("troca de sala: o que fica para trás", () => {
    it("aTrocaVindaDaNoiteNaoMudaOMomentoNemNaVolta", async () => {
      // A cena atrás da entrada segue sendo a noite: se o momento oscilasse, a volta pareceria uma
      // passagem ao vivo e as notas do rádio tocariam de novo.
      const { sessao } = naSala(
        visao({
          fase: "REVELADO",
          resultado: { secundariaA: "manta", secundariaB: "banco", ladoTelescopio: "esquerda" },
        }),
      );
      const daNoite = { momento: "noite", ladoTelescopio: "esquerda" };

      await sessao.receberConvite("outra");
      expect(sessao.obter()).toMatchObject({ tela: "entrada", ...daNoite });

      sessao.continuarNoTerraco();
      expect(sessao.obter()).toMatchObject({ tela: "montagem", ...daNoite });
    });

    it("continuarNoTerracoNaoTrazASelecaoDeAntes", async () => {
      const { sessao } = naSala();
      await sessao.escolherPeca("telescopio", true);
      await sessao.receberConvite("outra");

      sessao.continuarNoTerraco();

      expect(sessao.obter()).toMatchObject({ tela: "montagem", selecionada: null, sugerindo: null });
    });

    it("continuarNoTerracoAnunciaAVolta", async () => {
      const { sessao, aviso } = naSala();
      await sessao.receberConvite("outra");

      sessao.continuarNoTerraco();

      expect(aviso.avisar).toHaveBeenLastCalledWith("De volta ao terraço com Bruno.");
    });

    it("continuarNoTerracoContaOQueMudouDuranteATroca", async () => {
      const { sessao, doPolling, aviso } = naSala();
      await sessao.receberConvite("outra");
      doPolling().aoReceber(visao({ versao: 4, prontos: { voce: false, parceiro: true } }));
      expect(aviso.avisar).not.toHaveBeenCalledWith("Bruno confirmou esta composição.");

      sessao.continuarNoTerraco();

      expect(aviso.avisar).toHaveBeenLastCalledWith("De volta ao terraço com Bruno. Bruno confirmou esta composição.");
    });

    it("respostaDaAcaoEmVooNaoFalaSobreAEntrada", async () => {
      const pronto = adiada();
      const { sessao, aviso } = naSala(visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), {
        api: { marcarPronto: vi.fn(() => pronto.promessa) },
      });
      const envio = sessao.confirmar();
      await sessao.receberConvite("outra");

      pronto.resolver(resposta(visao({ versao: 4, fase: "REVELADO" })));
      await envio;

      expect(aviso.avisar).not.toHaveBeenCalledWith("Vocês confirmaram. Olhem o céu.");
    });

    it("sugestaoQueExpiraNaTrocaNaoApagaOAvisoDaEntrada", async () => {
      const { sessao, doPolling, aviso } = naSala(visaoDeBrunoComSinal({ sinal: null }));
      doPolling().aoReceber(visaoDeBrunoComSinal());
      await sessao.receberConvite("outra");
      aviso.avisar.mockClear();

      doPolling().aoReceber(visaoDeBrunoComSinal({ versao: 5, sinal: null }));

      expect(aviso.avisar).not.toHaveBeenCalled();
    });

    it("salaQueAcabaComOConviteDaCargaEmConferenciaNaoMandaCriarOutro", () => {
      const { sessao, doPolling, aviso } = montar({ convite: "abc" });
      sessao.iniciar();
      doPolling().aoReceber(visao());

      doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);

      expect(sessao.obter()).toMatchObject({ tela: "entrada", comConvite: true });
      expect(aviso.avisar).toHaveBeenLastCalledWith("O terraço anterior terminou. Você pode entrar no convite.");
    });

    it("oSufixoDoEscSegueOTecladoDeAgora", async () => {
      let toque = true;
      const { sessao } = naSala(visao(), { ehToque: () => toque });
      toque = false;

      await sessao.escolherPeca("telescopio", true);

      expect(sessao.obter()).toMatchObject({
        instrucao: "Escolha onde o telescópio fica: na área de observação, no centro. Esc cancela.",
      });
    });
  });

  it("continuarNoTerracoDesisteDaTroca", async () => {
    const { sessao, api } = naSala();
    await sessao.receberConvite("outra");

    sessao.continuarNoTerraco();

    expect(sessao.obter()).toMatchObject({ tela: "montagem" });
    await sessao.escolherPeca("telescopio", true);
    expect(sessao.obter()).toMatchObject({ selecionada: "telescopio" });
    expect(api.sair).not.toHaveBeenCalled();
  });

  it("conviteSemSessaoMostraAEntradaComConvite", async () => {
    const { sessao, doPolling } = montar();
    sessao.iniciar();
    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);

    await sessao.receberConvite("abc");

    expect(sessao.obter()).toMatchObject({ tela: "entrada", comConvite: true, trocaDeSala: false });
  });

  it("queda transitória avisa com detalhe e a volta avisa uma vez", () => {
    const { sessao, doPolling, aviso } = montar();
    sessao.iniciar();

    doPolling().aoFalhar(new ErroApi({ status: 0, codigo: "REDE" }), 4000);
    doPolling().aoRecuperar();
    doPolling().aoRecuperar();

    expect(aviso.avisarComDetalhe).toHaveBeenCalledWith(
      "Sem conexão com o servidor.",
      "Nova tentativa em 4 s.",
      "erro",
    );
    expect(aviso.avisar.mock.calls).toEqual([["Conexão de volta."]]);
  });

  it("sala encerrada pelo parceiro despede com o nome dele, sem dizer quem saiu", () => {
    const { sessao, doPolling } = naSala();

    doPolling().aoFalhar(new ErroApi({ status: 410, codigo: "SALA_ENCERRADA", motivo: "SAIU" }), null);

    expect(sessao.obter()).toMatchObject({
      tela: "encerrado",
      titulo: "O encontro terminou",
      texto: "Que bom montar o terraço com Bruno.",
    });
  });

  describe("terraço que acaba antes de alguém entrar", () => {
    const ESPERA = visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" });
    const SEM_ENCONTRO = {
      tela: "encerrado",
      titulo: "Terraço encerrado",
      texto: "Ninguém chegou a entrar. Crie outro quando quiser.",
    };

    it("encerrarAPropriaEsperaNaoFalaDeEncontro", async () => {
      const { sessao } = naSala(ESPERA, { api: { sair: vi.fn(() => Promise.resolve(resposta(null, null))) } });

      await sessao.encerrar();

      expect(sessao.obter()).toMatchObject(SEM_ENCONTRO);
    });

    it("esperaEncerradaEmOutraAbaNaoFalaDeEncontro", () => {
      const { sessao, doPolling } = naSala(ESPERA);

      doPolling().aoFalhar(new ErroApi({ status: 410, codigo: "SALA_ENCERRADA", motivo: "SAIU" }), null);

      expect(sessao.obter()).toMatchObject(SEM_ENCONTRO);
    });

    it("segundaEsperaNaMesmaAbaNaoHerdaOParceiroDaSalaAnterior", async () => {
      const { sessao, doPolling } = naSala(visao(), {
        api: { criarSala: vi.fn(() => Promise.resolve(resposta(ESPERA, '"v1"'))) },
      });
      doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);
      sessao.criarOutro();
      await sessao.enviarApelido("Ana");

      doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);

      expect(sessao.obter()).toMatchObject(SEM_ENCONTRO);
    });

    it("recarregarDepoisQueOParceiroSaiuContinuaAgradecendoOEncontro", () => {
      const { sessao, doPolling } = montar();
      sessao.iniciar();

      doPolling().aoFalhar(new ErroApi({ status: 410, codigo: "SALA_ENCERRADA", motivo: "SAIU" }), null);

      expect(sessao.obter()).toMatchObject({
        titulo: "O encontro terminou",
        texto: "Que bom montar o terraço a dois.",
      });
    });
  });

  it("criar a sala começa a sessão com o ETag da resposta", async () => {
    const criada = visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" });
    const { sessao, doPolling, polling } = montar({
      api: { criarSala: vi.fn(() => Promise.resolve(resposta(criada, '"v1"'))) },
    });
    sessao.iniciar();
    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);

    await sessao.enviarApelido("Ana");

    expect(sessao.obter()).toMatchObject({ tela: "convite", enviando: null });
    expect(polling.aceitar).toHaveBeenLastCalledWith('"v1"');
    expect(polling.iniciar).toHaveBeenCalledTimes(2);
  });

  it("apelido recusado pelo servidor marca o erro e pede foco no campo", async () => {
    const { sessao, doPolling } = montar({
      api: { criarSala: vi.fn(() => Promise.reject(new ErroApi({ status: 400, codigo: "APELIDO_INVALIDO" }))) },
    });
    sessao.iniciar();
    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);
    sessao.consumirFoco();

    await sessao.enviarApelido("Ana");

    expect(sessao.obter()).toMatchObject({
      tela: "entrada",
      enviando: null,
      erroApelido: "Use de 1 a 20 caracteres no apelido.",
    });
    expect(sessao.consumirFoco()).toEqual({ alvo: "apelido" });
  });

  it("abrir e fechar a confirmação de saída move o foco", () => {
    const { sessao } = naSala();

    sessao.abrirSaida();
    const aberta = sessao.obter().confirmandoSaida;
    const focoAoAbrir = sessao.consumirFoco();
    sessao.fecharSaida();

    expect([aberta, focoAoAbrir]).toEqual([true, { alvo: "continuar" }]);
    expect(sessao.obter().confirmandoSaida).toBe(false);
    expect(sessao.consumirFoco()).toEqual({ alvo: "sair" });
  });

  it("Esc cancela a seleção e devolve o foco ao item", async () => {
    const { sessao } = naSala();
    await sessao.escolherPeca("manta", true);

    sessao.cancelarSelecao();

    expect(sessao.obter()).toMatchObject({ selecionada: null });
    expect(sessao.consumirFoco()).toEqual({ alvo: "item", peca: "manta" });
  });

  it("o som alterna e desliga quando a sessão termina", () => {
    const { sessao, doPolling } = naSala();

    sessao.alternarSom();
    const ligado = sessao.obter().somLigado;
    doPolling().aoFalhar(new ErroApi({ status: 410, codigo: "SALA_ENCERRADA", motivo: "EXPIROU" }), null);

    expect([ligado, sessao.obter().somLigado]).toEqual([true, false]);
  });

  it("nova tentativa de entrar limpa o erro do apelido", async () => {
    const respostas = [
      () => Promise.reject(new ErroApi({ status: 400, codigo: "APELIDO_INVALIDO" })),
      () => Promise.reject(new ErroApi({ status: 0, codigo: "REDE" })),
    ];
    const { sessao, doPolling } = montar({
      api: { criarSala: vi.fn(() => respostas.shift()?.() ?? pendente()) },
    });
    sessao.iniciar();
    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);
    await sessao.enviarApelido("");

    await sessao.enviarApelido("Ana");

    expect(sessao.obter()).toMatchObject({ tela: "entrada", erroApelido: "" });
  });

  it("limparErroApelido apaga o erro marcado pelo servidor", async () => {
    const { sessao, doPolling } = montar({
      api: { criarSala: vi.fn(() => Promise.reject(new ErroApi({ status: 400, codigo: "APELIDO_INVALIDO" }))) },
    });
    sessao.iniciar();
    doPolling().aoFalhar(new ErroApi({ status: 401, codigo: "SEM_ASSENTO" }), null);
    await sessao.enviarApelido("");

    sessao.limparErroApelido();

    expect(sessao.obter()).toMatchObject({ tela: "entrada", erroApelido: "" });
  });

  it("parar desliga o polling", () => {
    const { sessao, polling } = montar();
    sessao.iniciar();

    sessao.parar();

    expect(polling.parar).toHaveBeenCalledOnce();
  });

  it("409 sem visão redesenha e consulta a sala na hora", async () => {
    const recusa = new ErroApi({ status: 409, codigo: "VERSAO_OBSOLETA" });
    const { sessao, aviso, polling } = naSala(visao(), {
      api: { moverPeca: vi.fn(() => Promise.reject(recusa)) },
    });
    await sessao.escolherPeca("telescopio", true);

    await sessao.escolherLugar("C1", null);

    expect(polling.consultarAgora).toHaveBeenCalledOnce();
    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(aviso.avisar).toHaveBeenLastCalledWith("A composição mudou; veja a versão atual.", "erro");
  });

  it("409 com visão em que a peça deixou de estar selecionável devolve o foco ao item", async () => {
    const resultado = { secundariaA: "manta", secundariaB: "lanterna", ladoTelescopio: "esquerda" };
    const recusa = new ErroApi({ status: 409, codigo: "FASE_INVALIDA", visao: visao({ fase: "REVELADO", resultado }) });
    const { sessao } = naSala(visao(), { api: { moverPeca: vi.fn(() => Promise.reject(recusa)) } });
    await sessao.escolherPeca("telescopio", true);
    sessao.consumirFoco();

    await sessao.escolherLugar("C1", null);

    expect(sessao.consumirFoco()).toEqual({ alvo: "item", peca: "telescopio" });
  });

  it("sair com erro fora da API reabre o polling e avisa", async () => {
    const { sessao, polling, aviso } = naSala(visao(), {
      api: { sair: vi.fn(() => Promise.reject(new TypeError("quebrou"))) },
    });

    await sessao.encerrar();

    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(polling.iniciar).toHaveBeenCalledTimes(2);
    expect(aviso.avisar).toHaveBeenLastCalledWith("O servidor não aceitou o pedido (0). Tente de novo.", "erro");
  });

  it("ação aceita sem a visão na resposta solta o envio, avisa e propaga o defeito", async () => {
    const { sessao, aviso } = naSala(visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), {
      api: { marcarPronto: vi.fn(() => Promise.resolve(resposta(null))) },
    });
    const ouvinte = vi.fn();
    sessao.assinar(ouvinte);

    await expect(sessao.confirmar()).rejects.toThrow("Resposta da API sem a visão da sala");

    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(ouvinte).toHaveBeenCalledTimes(2);
    expect(aviso.avisar).toHaveBeenLastCalledWith(
      "Algo deu errado ao falar com o servidor. Recarregue a página.",
      "erro",
    );
  });

  it("ação em voo que responde depois de a sessão encerrar é descartada e não trava o próximo clique", async () => {
    const pronto = adiada();
    const criada = visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" });
    const { sessao, doPolling, polling, api } = naSala(visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), {
      api: {
        marcarPronto: vi.fn(() => pronto.promessa),
        criarSala: vi.fn(() => Promise.resolve(resposta(criada, '"v1"'))),
      },
    });
    const envio = sessao.confirmar();
    doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);
    expect(sessao.obter()).toMatchObject({ tela: "encerrado", enviando: null });
    const encerrado = sessao.obter();

    pronto.resolver(resposta(visao({ versao: 9, prontos: { voce: true, parceiro: false } }), '"velho"'));
    await envio;

    expect(sessao.obter()).toBe(encerrado);
    expect(polling.aceitar).not.toHaveBeenCalledWith('"velho"');
    sessao.criarOutro();
    await sessao.enviarApelido("Ana");
    expect(api.criarSala).toHaveBeenCalledExactlyOnceWith("Ana");
    expect(sessao.obter()).toMatchObject({ tela: "convite", enviando: null });
  });

  it("recusa com visão de uma ação da sessão encerrada não entra na sessão nova", async () => {
    const pronto = adiada();
    const criada = visao({ fase: "AGUARDANDO_PAR", parceiro: null, convite: "abc" });
    const { sessao, doPolling, aviso } = naSala(visao({ confirmacao: { podeConfirmar: true, faltam: 0 } }), {
      api: {
        marcarPronto: vi.fn(() => pronto.promessa),
        criarSala: vi.fn(() => Promise.resolve(resposta(criada, '"v1"'))),
      },
    });
    const envio = sessao.confirmar();
    doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);
    sessao.criarOutro();
    await sessao.enviarApelido("Ana");
    const novaSessao = sessao.obter();
    aviso.avisar.mockClear();

    pronto.rejeitar(new ErroApi({ status: 409, codigo: "VERSAO_OBSOLETA", visao: visao({ versao: 9 }) }));
    await envio;

    expect(sessao.obter()).toBe(novaSessao);
    expect(aviso.avisar).not.toHaveBeenCalled();
  });

  it("erro fora da API no polling mantém a tela, apaga a noite e o som e avisa", () => {
    const resultado = { secundariaA: "manta", secundariaB: "lanterna", ladoTelescopio: "esquerda" };
    const { sessao, doPolling, aviso } = naSala(visao({ fase: "REVELADO", resultado }));
    sessao.alternarSom();

    doPolling().aoFalhar(new TypeError("quebrou"), null);

    expect(sessao.obter()).toMatchObject({
      tela: "montagem",
      somLigado: false,
      momento: "crepusculo",
      ladoTelescopio: null,
    });
    expect(aviso.avisar).toHaveBeenLastCalledWith(
      "Algo deu errado ao falar com o servidor. Recarregue a página.",
      "erro",
    );
  });

  it("depois de um erro fora da API, a tela mostrada continua a mesma nas mudanças seguintes", () => {
    const { sessao, doPolling } = naSala();
    doPolling().aoFalhar(new TypeError("quebrou"), null);

    sessao.alternarSom();
    sessao.abrirSaida();

    expect(sessao.obter()).toMatchObject({ tela: "montagem", somLigado: true, confirmandoSaida: true });
  });

  it("destaqueSaiDepoisDoTempo", () => {
    const agenda = agendaFalsa();
    const { sessao, doPolling } = naSala(visao(), { agendar: agenda.agendar });

    doPolling().aoReceber(comBancoEm("C2"));
    expect(destaquesDe(sessao.obter())).toEqual(["banco"]);

    agenda.avancar(DURACAO_DESTAQUE_MS - 1);
    expect(destaquesDe(sessao.obter())).toEqual(["banco"]);
    agenda.avancar(1);
    expect(destaquesDe(sessao.obter())).toEqual([]);
  });

  it("destaqueTambemNaRespostaDaPropriaAcao", async () => {
    const agenda = agendaFalsa();
    const telescopioEmC1 = { peca: "telescopio", assento: "A", lugar: "C1" } as const;
    const aceita = comBancoEm("C2");
    aceita.pecas = aceita.pecas.map((p) => (p.peca === "telescopio" ? { ...p, ...telescopioEmC1 } : p));
    const { sessao } = naSala(visao(), {
      agendar: agenda.agendar,
      api: { moverPeca: vi.fn(() => Promise.resolve(resposta(aceita))) },
    });
    await sessao.escolherPeca("telescopio", true);

    await sessao.escolherLugar("C1", null);

    expect(destaquesDe(sessao.obter())).toEqual(["banco"]);
  });

  it("mesmaPecaDeNovoReiniciaOTempo", () => {
    const agenda = agendaFalsa();
    const { sessao, doPolling } = naSala(visao(), { agendar: agenda.agendar });
    doPolling().aoReceber(comBancoEm("C2"));
    agenda.avancar(2000);

    doPolling().aoReceber(comBancoEm("C1", { versao: 4 }));
    agenda.avancar(2000);
    expect(destaquesDe(sessao.obter())).toEqual(["banco"]);
    agenda.avancar(DURACAO_DESTAQUE_MS - 2000);

    expect(destaquesDe(sessao.obter())).toEqual([]);
    expect(agenda.pendentes()).toBe(0);
  });

  it("limparSessaoCancelaOsTimers", () => {
    const agenda = agendaFalsa();
    const { doPolling } = naSala(visao(), { agendar: agenda.agendar });
    doPolling().aoReceber(comBancoEm("C2"));
    expect(agenda.pendentes()).toBe(1);

    doPolling().aoFalhar(ENCERRADA_PELO_PARCEIRO, null);

    expect(agenda.pendentes()).toBe(0);
  });
});

it("exclusaoDaOutraContaEncerraComTextoHonesto", () => {
  const { sessao, doPolling } = naSala();
  doPolling().aoFalhar(new ErroApi({ status: 410, codigo: "SALA_ENCERRADA", motivo: "CONTA_EXCLUIDA" }), null);
  expect(sessao.obter()).toMatchObject({
    tela: "encerrado",
    titulo: "O encontro terminou",
    texto: "A outra pessoa saiu do Duora.",
  });
});

describe("encerramento por acordo na conta", () => {
  it("pedirEncerramento marca envio, aplica visao com pedido proprio e avisa", async () => {
    const pendente_ = adiada();
    const { sessao, api, aviso } = naSala(visao(), {
      acesso: "conta",
      api: { pedirEncerramento: vi.fn(() => pendente_.promessa) },
    });

    const promessa = sessao.pedirEncerramento();
    expect(sessao.obter()).toMatchObject({ enviando: "pedir-encerramento" });
    await sessao.pedirEncerramento();
    expect(api.pedirEncerramento).toHaveBeenCalledOnce();

    pendente_.resolver(
      resposta(
        visao({
          encontro: { id: "enc-1", terminaEm: null, avisoFinal: false, pedidoDeEncerrar: { deVoce: true } },
        }),
      ),
    );
    await promessa;

    expect(sessao.obter()).toMatchObject({
      enviando: null,
      tela: "montagem",
    });
    expect(aviso.avisar).toHaveBeenLastCalledWith("Pedido para encerrar agora enviado.");
  });

  it("responderEncerramento com 204 leva a encontro-indisponivel encerrado", async () => {
    const { sessao, api } = naSala(visao(), {
      acesso: "conta",
      api: { responderEncerramento: vi.fn(() => Promise.resolve(resposta(null))) },
    });

    await sessao.responderEncerramento(true);

    expect(api.responderEncerramento).toHaveBeenCalledWith(true);
    expect(sessao.obter()).toMatchObject({
      tela: "encontro-indisponivel",
      titulo: "O encontro terminou.",
      enviando: null,
    });
  });

  it("responderEncerramento com recusa 200 limpa pedido e mantém encontro", async () => {
    const comPedido = visao({
      encontro: { id: "enc-1", terminaEm: null, avisoFinal: false, pedidoDeEncerrar: { deVoce: false } },
    });
    const { sessao, api, aviso } = naSala(comPedido, {
      acesso: "conta",
      api: { responderEncerramento: vi.fn(() => Promise.resolve(resposta(visao()))) },
    });

    await sessao.responderEncerramento(false);

    expect(api.responderEncerramento).toHaveBeenCalledWith(false);
    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(aviso.avisar).toHaveBeenLastCalledWith("Tudo bem, o encontro continua.");
  });

  it("responderEncerramento em 409 limpa enviando, revalida polling e avisa erro", async () => {
    const erro = new ErroApi({ status: 409, codigo: "ACAO_DE_ENCONTRO_INVALIDA" });
    const { sessao, polling, aviso } = naSala(visao(), {
      acesso: "conta",
      api: { responderEncerramento: vi.fn(() => Promise.reject(erro)) },
    });

    await sessao.responderEncerramento(true);

    expect(sessao.obter()).toMatchObject({ tela: "montagem", enviando: null });
    expect(polling.consultarAgora).toHaveBeenCalledOnce();
    expect(aviso.avisar).toHaveBeenLastCalledWith("Essa ação não vale neste momento do encontro.", "erro");
  });
});
