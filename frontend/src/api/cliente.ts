// Cliente da API do terraço sobre o transporte de http.ts. Não interpreta regras: devolve a
// visão ou lança ErroApi com o código do contrato.

import type { MotivoEncerramento, Visao } from "../dominio/visao";
import { ErroHttp, novaChaveDeIdempotencia, requisitarHttp, type RespostaHttp } from "./http";

interface DadosDoErro {
  status: number;
  codigo: string;
  motivo?: MotivoEncerramento | null;
  visao?: Visao | null;
  detalhe?: string;
}

export class ErroApi extends Error {
  readonly status: number;
  readonly codigo: string;
  readonly motivo: MotivoEncerramento | null;
  readonly visao: Visao | null;

  constructor({ status, codigo, motivo = null, visao = null, detalhe = "" }: DadosDoErro) {
    super(detalhe || codigo);
    this.name = "ErroApi";
    this.status = status;
    this.codigo = codigo;
    this.motivo = motivo;
    this.visao = visao;
  }

  /** Falha de rede ou do servidor: vale tentar de novo mais tarde. */
  get transitorio(): boolean {
    return (
      this.codigo !== "RESPOSTA_INVALIDA" &&
      (this.status === 0 || (this.status >= 500 && this.codigo !== "LIMITE_SALAS"))
    );
  }
}

export interface Resposta {
  naoMudou: boolean;
  visao: Visao | null;
  etag: string | null;
}

export interface ApiDoCenario {
  obterSala: (etag: string | null) => Promise<Resposta>;
  moverPeca: (peca: string, lugar: string | null, versaoEsperada: number) => Promise<Resposta>;
  sinalizar: (peca: string, lugar: string) => Promise<Resposta>;
  marcarPronto: (versao: number, pronto: boolean) => Promise<Resposta>;
  /** Pede para voltar à montagem; com o pedido do outro pendente, é o aceite. */
  pedirAjuste: () => Promise<Resposta>;
  /** Recusa o pedido do outro ou cancela o próprio. */
  recusarAjuste: () => Promise<Resposta>;
  /** Toca a própria lanterna da abertura; o servidor acende as duas se o outro tocou na janela. */
  tocarAbertura: () => Promise<Resposta>;
  sair: () => Promise<Resposta>;
  pedirEncerramento?: (chave?: string) => Promise<Resposta>;
  responderEncerramento?: (aceito: boolean) => Promise<Resposta>;
}

export interface Api extends ApiDoCenario {
  criarSala: (apelido: string) => Promise<Resposta>;
  entrar: (convite: string, apelido: string) => Promise<Resposta>;
}

/** Campos de erro que só a API do terraço manda, além do código. */
interface CorpoDeErroDaSala {
  motivo?: unknown;
  visao?: Visao | null;
}

/** Uma fase de jogo desconhecida não pode entrar na montagem nem no gerenciamento do foco. */
function exigirFaseConhecida(dados: unknown, status: number): Visao {
  const fase = typeof dados === "object" && dados !== null && "fase" in dados ? dados.fase : null;
  if (fase !== "AGUARDANDO_PAR" && fase !== "MONTANDO" && fase !== "REVELADO") {
    throw new ErroApi({ status, codigo: "RESPOSTA_INVALIDA" });
  }
  return dados as Visao;
}

function erroDaApi(erro: ErroHttp): ErroApi {
  const corpo = (erro.corpo ?? {}) as CorpoDeErroDaSala;
  return new ErroApi({
    status: erro.status,
    codigo: erro.codigo,
    motivo:
      corpo.motivo === "SAIU" ||
      corpo.motivo === "EXPIROU" ||
      corpo.motivo === "CANCELADA" ||
      corpo.motivo === "CONTA_EXCLUIDA"
        ? corpo.motivo
        : null,
    visao: corpo.visao == null ? null : exigirFaseConhecida(corpo.visao, erro.status),
    detalhe: erro.message,
  });
}

async function requisitar(
  metodo: "GET" | "POST",
  caminho: string,
  { corpo, cabecalhos, etag }: { corpo?: unknown; cabecalhos?: Record<string, string>; etag?: string | null } = {},
): Promise<Resposta> {
  let resposta: RespostaHttp;
  try {
    resposta = await requisitarHttp(metodo, caminho, { corpo, cabecalhos, etag });
  } catch (erro) {
    throw erro instanceof ErroHttp ? erroDaApi(erro) : erro;
  }

  if (resposta.status === 304) {
    return { naoMudou: true, visao: null, etag: etag ?? null };
  }
  if (resposta.status === 204) {
    return { naoMudou: false, visao: null, etag: null };
  }
  if (!resposta.dados) {
    throw new ErroApi({ status: resposta.status, codigo: "RESPOSTA_INVALIDA" });
  }
  // O 200 da sala traz a Visao serializada pelo room/Visao.java.
  return {
    naoMudou: false,
    visao: exigirFaseConhecida(resposta.dados, resposta.status),
    etag: resposta.cabecalhos.get("ETag"),
  };
}

export const api: Api = {
  ...acoesDoCenario("/sala"),
  criarSala: (apelido) => requisitar("POST", "/salas", { corpo: { apelido } }),
  entrar: (convite, apelido) => requisitar("POST", "/salas/entrar", { corpo: { convite, apelido } }),
  obterSala: async (etag) => {
    const resposta = await requisitar("GET", "/sala", { etag });
    // R1: o 204 da sala quer dizer "sem cookie", o mesmo caminho do antigo 401.
    if (!resposta.naoMudou && resposta.visao === null) {
      throw new ErroApi({ status: 401, codigo: "SEM_ASSENTO" });
    }
    return resposta;
  },
};

/** Dois transportes reais para a mesma composição; só o legado sabe criar e entrar por apelido. */
function acoesDoCenario(caminho: string): ApiDoCenario {
  return {
    obterSala: (etag) => requisitar("GET", caminho, { etag }),
    moverPeca: (peca, lugar, versaoEsperada) =>
      requisitar("POST", `${caminho}/pecas`, { corpo: { peca, lugar, versaoEsperada } }),
    sinalizar: (peca, lugar) => requisitar("POST", `${caminho}/sinal`, { corpo: { peca, lugar } }),
    marcarPronto: (versao, pronto) => requisitar("POST", `${caminho}/pronto`, { corpo: { versao, pronto } }),
    pedirAjuste: () => requisitar("POST", `${caminho}/ajustar`),
    recusarAjuste: () => requisitar("POST", `${caminho}/ajustar/recusar`),
    tocarAbertura: () => requisitar("POST", `${caminho}/abertura`),
    sair: () => requisitar("POST", `${caminho}/sair`),
  };
}

/** A identidade é a sessão da conta, sem pedido nem cookie de assento. 204 é encontro ausente. */
export const apiDoEncontro: ApiDoCenario = {
  ...acoesDoCenario("/encontro"),
  pedirEncerramento: (chave = novaChaveDeIdempotencia()) =>
    requisitar("POST", "/encontro/encerrar", { cabecalhos: { "Idempotency-Key": chave } }),
  responderEncerramento: (aceito) => requisitar("POST", "/encontro/encerrar/resposta", { corpo: { aceito } }),
};
