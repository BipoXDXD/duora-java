import { useQuery, useQueryClient, type QueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useRef, useState } from "react";
import {
  analisarConexaoDesfeita,
  analisarLeituraDaConexao,
  analisarPreferenciasDaConexao,
  analisarReferenciaDaConexao,
  aceitarConviteDaConversa,
  alterarAvisos,
  enviarMensagemDaConexao,
  convidarNaConversa,
  listarConexoes,
  listarMensagensDaConexao,
  marcarMensagensDaConexao,
  obterPerfilDaConexao,
  obterProximoPasso,
  obterConviteDaConexao,
  ocultarConversa,
  type ConexaoResumo,
  type MensagemDaConexao,
} from "../api/conexoes";
import { ErroHttp, novaChaveDeIdempotencia } from "../api/http";
import { analisarConexaoCriada } from "../api/decisao";
import { pedirAssento } from "../api/encontros";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";
import { limparRecusasDasSugestoes } from "./recusaDaSugestao";

const VAZIAS: MensagemDaConexao[] = [];
const chaveIndisponivel = (id: string) => ["conexoes", "indisponiveis", id];
const chaveMensagens = (id: string) => ["conexoes", id, "mensagens"];

export function conexaoIndisponivel(cliente: QueryClient, id: string): boolean {
  return cliente.getQueryData<boolean>(chaveIndisponivel(id)) === true;
}

/** A lápide não contém dados privados e impede GETs tardios de recriarem qualquer cache do vínculo. */
export function invalidarConexao(cliente: QueryClient, id: string): void {
  limparRecusasDasSugestoes(id);
  cliente.setQueryData(chaveIndisponivel(id), true);
  void cliente.cancelQueries({ queryKey: ["conexoes", id] });
  cliente.removeQueries({ queryKey: ["conexoes", id] });
  void cliente.cancelQueries({ queryKey: ["conexoes", "lista"] });
  cliente.setQueriesData<ConexaoResumo[]>({ queryKey: ["conexoes", "lista"] }, (atual) =>
    atual?.filter((item) => item.id !== id),
  );
}

function useIndisponivel(id: string): boolean {
  return (
    useQuery({ queryKey: chaveIndisponivel(id), queryFn: () => false, enabled: false, gcTime: Infinity }).data === true
  );
}

function opcoesDaListaDeConexoes(cliente: QueryClient, ocultas: boolean) {
  return {
    queryKey: ocultas ? ["conexoes", "lista", "ocultas"] : ["conexoes", "lista"],
    gcTime: 0,
    retry: false,
    queryFn: async ({ signal }: { signal: AbortSignal }) => {
      const lista = await listarConexoes(signal, ocultas);
      if (signal.aborted) throw new DOMException("Pedido cancelado", "AbortError");
      return lista.filter((item) => item.oculta === ocultas && !conexaoIndisponivel(cliente, item.id));
    },
  };
}

/** Leitura dos metadados já autorizados; não inicia GET ou assinatura de eventos adicional. */
export function useResumoDaConexaoEmCache(id: string): ConexaoResumo | undefined {
  const cliente = useQueryClient();
  const visiveis = useQuery({ ...opcoesDaListaDeConexoes(cliente, false), enabled: false });
  const ocultas = useQuery({ ...opcoesDaListaDeConexoes(cliente, true), enabled: false });
  return visiveis.data?.find((item) => item.id === id) ?? ocultas.data?.find((item) => item.id === id);
}

/** Visíveis e ocultas usam o mesmo prefixo de invalidação, com resultados independentes. */
export function useListaDeConexoes(ocultas: boolean, eventos: Canal = canal, habilitada = true) {
  const cliente = useQueryClient();
  const consulta = useQuery({ ...opcoesDaListaDeConexoes(cliente, ocultas), enabled: habilitada });
  const atualizar = () => {
    if (habilitada) void consulta.refetch();
  };
  useAoReconectar(atualizar, eventos);
  useEvento<unknown>(
    "chat.conexao.mensagem",
    (dados) => {
      if (analisarReferenciaDaConexao(dados) !== null) atualizar();
    },
    eventos,
  );
  useEvento<unknown>(
    "chat.conexao.lida",
    (dados) => {
      if (analisarLeituraDaConexao(dados) !== null) atualizar();
    },
    eventos,
  );
  useEvento<unknown>(
    "conexao.preferencias",
    (dados) => {
      if (analisarPreferenciasDaConexao(dados) !== null) atualizar();
    },
    eventos,
  );
  useEvento<unknown>(
    "conexao.criada",
    (dados) => {
      if (analisarConexaoCriada(dados) !== null) atualizar();
    },
    eventos,
  );
  useEvento<unknown>(
    "conexao.desfeita",
    (dados) => {
      const referencia = analisarConexaoDesfeita(dados);
      if (referencia !== null) {
        invalidarConexao(cliente, referencia.conexaoId);
        atualizar();
      }
    },
    eventos,
  );
  return consulta;
}

export function usePreferenciasDaConversa(id: string, eventos: Canal) {
  const cliente = useQueryClient();
  const indisponivel = useIndisponivel(id);
  const visiveis = useListaDeConexoes(false, eventos, !indisponivel);
  const ocultas = useListaDeConexoes(true, eventos, !indisponivel);
  const resumo = visiveis.data?.find((item) => item.id === id) ?? ocultas.data?.find((item) => item.id === id);
  const pedido = useRef<AbortController | null>(null);
  const contextoAtivo = useRef(false);
  const [ocupacao, definirOcupacao] = useState<string | null>(null);
  const [erro, definirErro] = useState<string | null>(null);
  useEffect(() => {
    contextoAtivo.current = true;
    const parar = cliente.getQueryCache().subscribe((evento) => {
      const chave: unknown = evento.query.queryKey;
      // A lápide própria muda na revogação e sai na limpeza da sessão. GC de conteúdo não é esse corte.
      if (
        Array.isArray(chave) &&
        chave.length === 3 &&
        chave[0] === "conexoes" &&
        chave[1] === "indisponiveis" &&
        chave[2] === id &&
        (evento.type === "removed" || (evento.type === "updated" && conexaoIndisponivel(cliente, id)))
      ) {
        contextoAtivo.current = false;
        pedido.current?.abort();
      }
    });
    return () => {
      contextoAtivo.current = false;
      parar();
      pedido.current?.abort();
      pedido.current = null;
    };
  }, [cliente, id]);
  async function alterar(campo: "oculta" | "avisos", valor: boolean): Promise<boolean> {
    const cicloAtivo = () => contextoAtivo.current;
    if (
      resumo === undefined ||
      indisponivel ||
      conexaoIndisponivel(cliente, id) ||
      !cicloAtivo() ||
      pedido.current !== null
    )
      return false;
    const controlador = new AbortController();
    const podeConfirmar = () =>
      pedido.current === controlador &&
      cicloAtivo() &&
      !controlador.signal.aborted &&
      !conexaoIndisponivel(cliente, id);
    pedido.current = controlador;
    definirOcupacao(id);
    definirErro(null);
    try {
      if (campo === "oculta") await ocultarConversa(id, valor, controlador.signal);
      else await alterarAvisos(id, valor, controlador.signal);
      if (!podeConfirmar()) return false;
      await cliente.invalidateQueries({ queryKey: ["conexoes", "lista"] });
      return podeConfirmar();
    } catch (falha) {
      if (podeConfirmar()) {
        if (falha instanceof ErroHttp && falha.status === 404) invalidarConexao(cliente, id);
        else definirErro("Não foi possível alterar as opções da conversa. Tente de novo.");
      }
      return false;
    } finally {
      if (pedido.current === controlador) {
        pedido.current = null;
        if (cicloAtivo()) definirOcupacao(null);
      }
    }
  }
  return { resumo: indisponivel ? undefined : resumo, ocupada: ocupacao === id, erro, alterar };
}

export function useProximoPasso(id: string, eventos: Canal) {
  const cliente = useQueryClient();
  const indisponivel = useIndisponivel(id);
  const consulta = useQuery({
    queryKey: ["conexoes", id, "proximo-passo"],
    enabled: !indisponivel,
    gcTime: 0,
    retry: false,
    queryFn: async ({ signal }) => {
      const resultado = await obterProximoPasso(id, signal);
      if (signal.aborted || conexaoIndisponivel(cliente, id)) throw new DOMException("Pedido cancelado", "AbortError");
      return resultado;
    },
  });
  useAoReconectar(() => {
    if (!indisponivel) void consulta.refetch();
  }, eventos);
  useEvento<unknown>(
    "chat.conexao.mensagem",
    (dados) => {
      if (!indisponivel && analisarReferenciaDaConexao(dados)?.conexaoId === id) void consulta.refetch();
    },
    eventos,
  );
  return consulta;
}

export function useConviteDaConexao(id: string, encontroId: string, eventos: Canal) {
  const cliente = useQueryClient();
  const indisponivel = useIndisponivel(id);
  const consulta = useQuery({
    queryKey: ["conexoes", id, "convites", encontroId],
    enabled: !indisponivel,
    gcTime: 0,
    retry: false,
    queryFn: async ({ signal }) => {
      try {
        const resultado = await obterConviteDaConexao(id, encontroId, signal);
        if (signal.aborted || conexaoIndisponivel(cliente, id))
          throw new DOMException("Pedido cancelado", "AbortError");
        return resultado;
      } catch (erro) {
        if (signal.aborted || conexaoIndisponivel(cliente, id))
          throw new DOMException("Pedido cancelado", "AbortError");
        // A vida do convite não determina a vida da conversa.
        if (erro instanceof ErroHttp && erro.status === 404) return null;
        throw erro;
      }
    },
  });
  useAoReconectar(() => {
    if (!indisponivel) void consulta.refetch();
  }, eventos);
  return consulta;
}

/** Perfil e foto compartilham o mesmo corte que o histórico; não sobrevivem à última tela aberta. */
export function usePerfilDaConexao(id: string, eventos: Canal = canal) {
  const cliente = useQueryClient();
  const indisponivel = useIndisponivel(id);
  const revogar = useCallback(() => {
    invalidarConexao(cliente, id);
  }, [cliente, id]);
  const consulta = useQuery({
    queryKey: ["conexoes", id, "perfil"],
    enabled: !indisponivel,
    gcTime: 0,
    retry: false,
    queryFn: async ({ signal }) => {
      try {
        const perfil = await obterPerfilDaConexao(id, signal);
        if (signal.aborted || conexaoIndisponivel(cliente, id))
          throw new DOMException("Pedido cancelado", "AbortError");
        return perfil;
      } catch (erro) {
        if (erro instanceof ErroHttp && erro.status === 404) revogar();
        throw erro;
      }
    },
  });
  useEvento<unknown>(
    "conexao.desfeita",
    (dados) => {
      if (analisarConexaoDesfeita(dados)?.conexaoId === id) revogar();
    },
    eventos,
  );
  useAoReconectar(() => {
    if (!indisponivel) void consulta.refetch();
  }, eventos);
  return { ...consulta, data: indisponivel ? undefined : consulta.data, indisponivel, revogar };
}

interface PedidosDaConversa {
  controlador: AbortController;
  geracao: number;
  cursor: number;
  inicializada: boolean;
  executando: boolean;
  solicitada: boolean;
  enviando: boolean;
  anteriores: boolean;
  leitura: number;
  leituraPendente: number;
  marcando: boolean;
  intencao: { texto: string; chave: string } | null;
  convite: { cenario: string; chave: string } | null;
  aceites: Map<string, string>;
  recuperar: () => Promise<void>;
}

function mesclar(atual: MensagemDaConexao[], novas: MensagemDaConexao[]): MensagemDaConexao[] {
  const porId = new Map(atual.map((item) => [item.id, item]));
  for (const item of novas) porId.set(item.id, item);
  return [...porId.values()].sort((a, b) => a.seq - b.seq);
}

/** Cursor confirmado só avança depois de incorporar páginas REST. SSE e resposta do envio não o movem. */
export function useConversa(id: string, eventos: Canal = canal) {
  const cliente = useQueryClient();
  const indisponivel = useIndisponivel(id);
  const geracao = useRef(0);
  const pedidos = useRef<PedidosDaConversa | null>(null);
  const [falha, definirFalha] = useState<{ id: string; texto: string | null }>({ id, texto: null });
  const [falhaDeLeitura, definirFalhaDeLeitura] = useState<{ id: string; texto: string | null }>({ id, texto: null });
  const [envio, definirEnvio] = useState<string | null>(null);
  const [historico, definirHistorico] = useState({ id, temAnteriores: false, carregando: false });
  const consulta = useQuery({ queryKey: chaveMensagens(id), queryFn: () => VAZIAS, enabled: false, gcTime: 0 });

  const revogar = useCallback(() => {
    geracao.current += 1;
    pedidos.current?.controlador.abort();
    invalidarConexao(cliente, id);
  }, [cliente, id]);
  const vigente = useCallback(
    (pedido: PedidosDaConversa) =>
      pedido.geracao === geracao.current && !pedido.controlador.signal.aborted && !conexaoIndisponivel(cliente, id),
    [cliente, id],
  );
  const incorporar = useCallback(
    (pedido: PedidosDaConversa, novas: MensagemDaConexao[]) => {
      if (vigente(pedido))
        cliente.setQueryData<MensagemDaConexao[]>(chaveMensagens(id), (atual = []) => mesclar(atual, novas));
    },
    [cliente, id, vigente],
  );
  const registrarFalha = useCallback(
    (pedido: PedidosDaConversa, erro: unknown, leitura = false) => {
      if (!vigente(pedido)) return;
      if (erro instanceof ErroHttp && erro.status === 404) revogar();
      else {
        const definir = leitura ? definirFalhaDeLeitura : definirFalha;
        definir({
          id,
          texto:
            erro instanceof ErroHttp
              ? (erro.mensagem ?? "Não foi possível atualizar a conversa. Tente de novo.")
              : "Não foi possível atualizar a conversa. Tente de novo.",
        });
      }
    },
    [id, revogar, vigente],
  );

  useEffect(() => {
    if (indisponivel) return;
    geracao.current += 1;
    const pedido: PedidosDaConversa = {
      controlador: new AbortController(),
      geracao: geracao.current,
      cursor: 0,
      inicializada: false,
      executando: false,
      solicitada: false,
      enviando: false,
      anteriores: false,
      leitura: 0,
      leituraPendente: 0,
      marcando: false,
      intencao: null,
      convite: null,
      aceites: new Map(),
      recuperar: async () => {
        if (!vigente(pedido)) return;
        if (pedido.executando) {
          pedido.solicitada = true;
          return;
        }
        pedido.executando = true;
        // SSE pode alterar a flag enquanto uma página está aguardando a rede.
        const outraRecuperacaoSolicitada = () => pedido.solicitada && vigente(pedido);
        try {
          do {
            pedido.solicitada = false;
            if (!pedido.inicializada) {
              const lote = await listarMensagensDaConexao(id, {}, pedido.controlador.signal);
              if (!vigente(pedido)) return;
              incorporar(pedido, lote);
              pedido.cursor = Math.max(0, ...lote.map((item) => item.seq));
              pedido.inicializada = true;
              definirHistorico({ id, temAnteriores: lote.length === 30, carregando: false });
            } else {
              while (vigente(pedido)) {
                const lote = await listarMensagensDaConexao(id, { depois: pedido.cursor }, pedido.controlador.signal);
                if (!vigente(pedido)) return;
                if (lote.length === 0) break;
                const proximo = Math.max(...lote.map((item) => item.seq));
                if (proximo <= pedido.cursor) throw new ErroHttp({ status: 200, codigo: "RESPOSTA_INVALIDA" });
                incorporar(pedido, lote);
                pedido.cursor = proximo;
              }
            }
          } while (outraRecuperacaoSolicitada());
          if (vigente(pedido)) definirFalha({ id, texto: null });
        } catch (erro) {
          registrarFalha(pedido, erro);
        } finally {
          pedido.executando = false;
        }
      },
    };
    pedidos.current = pedido;
    const pararAoEsquecer = cliente.getQueryCache().subscribe((evento) => {
      const chave: unknown = evento.query.queryKey;
      if (
        evento.type === "removed" &&
        Array.isArray(chave) &&
        chave[0] === "conexoes" &&
        chave[1] === id &&
        chave[2] === "mensagens"
      ) {
        pedido.controlador.abort();
        if (geracao.current === pedido.geracao) geracao.current += 1;
      }
    });
    let aguardandoPrimeiraAbertura = eventos.estado() !== "conectado";
    const pararAoAbrir = aguardandoPrimeiraAbertura
      ? eventos.aoMudarEstado(() => {
          if (aguardandoPrimeiraAbertura && eventos.estado() === "conectado") {
            aguardandoPrimeiraAbertura = false;
            void pedido.recuperar();
          }
        })
      : undefined;
    void pedido.recuperar();
    return () => {
      pararAoAbrir?.();
      pararAoEsquecer();
      pedido.controlador.abort();
      geracao.current += 1;
    };
  }, [cliente, eventos, id, indisponivel, incorporar, registrarFalha, vigente]);

  const recuperar = useCallback(() => {
    void pedidos.current?.recuperar();
  }, []);
  useEvento<unknown>(
    "chat.conexao.mensagem",
    (dados) => {
      if (analisarReferenciaDaConexao(dados)?.conexaoId === id) recuperar();
    },
    eventos,
  );
  useEvento<unknown>(
    "conexao.desfeita",
    (dados) => {
      if (analisarConexaoDesfeita(dados)?.conexaoId === id) revogar();
    },
    eventos,
  );
  useAoReconectar(recuperar, eventos);

  async function enviar(texto: string): Promise<boolean> {
    const pedido = pedidos.current;
    if (pedido === null || !vigente(pedido) || pedido.enviando) return false;
    const aparado = texto.trim();
    if (aparado === "" || Array.from(aparado).length > 1000) return false;
    if (pedido.intencao?.texto !== aparado) pedido.intencao = { texto: aparado, chave: novaChaveDeIdempotencia() };
    pedido.enviando = true;
    definirEnvio(id);
    definirFalha({ id, texto: null });
    try {
      const criada = await enviarMensagemDaConexao(id, aparado, pedido.intencao.chave, pedido.controlador.signal);
      if (!vigente(pedido)) return false;
      incorporar(pedido, [criada]);
      pedido.intencao = null;
      void cliente.invalidateQueries({ queryKey: ["conexoes", "lista"] });
      void cliente.invalidateQueries({ queryKey: ["conexoes", id, "proximo-passo"] });
      return true;
    } catch (erro) {
      registrarFalha(pedido, erro);
      return false;
    } finally {
      pedido.enviando = false;
      if (vigente(pedido)) definirEnvio(null);
    }
  }

  async function carregarAnteriores(): Promise<void> {
    const pedido = pedidos.current;
    const primeira = cliente.getQueryData<MensagemDaConexao[]>(chaveMensagens(id))?.[0];
    if (pedido === null || primeira === undefined || !vigente(pedido) || pedido.anteriores) return;
    pedido.anteriores = true;
    definirHistorico((atual) => ({ ...atual, carregando: true }));
    try {
      const lote = await listarMensagensDaConexao(id, { antes: primeira.seq }, pedido.controlador.signal);
      if (!vigente(pedido)) return;
      incorporar(pedido, lote);
      definirHistorico({ id, temAnteriores: lote.length === 30, carregando: false });
    } catch (erro) {
      registrarFalha(pedido, erro);
    } finally {
      pedido.anteriores = false;
      if (vigente(pedido)) definirHistorico((atual) => ({ ...atual, carregando: false }));
    }
  }

  async function convidar(cenario: string): Promise<boolean> {
    const pedido = pedidos.current;
    if (pedido === null || !vigente(pedido) || pedido.enviando) return false;
    if (pedido.convite?.cenario !== cenario) pedido.convite = { cenario, chave: novaChaveDeIdempotencia() };
    pedido.enviando = true;
    definirEnvio(id);
    try {
      const criada = await convidarNaConversa(id, cenario, pedido.convite.chave, pedido.controlador.signal);
      if (!vigente(pedido)) return false;
      incorporar(pedido, [criada]);
      pedido.convite = null;
      void cliente.invalidateQueries({ queryKey: ["conexoes", "lista"] });
      void cliente.invalidateQueries({ queryKey: ["conexoes", id, "proximo-passo"] });
      return true;
    } catch (erro) {
      if (vigente(pedido) && erro instanceof ErroHttp && erro.codigo === "CONEXAO_INEXISTENTE") revogar();
      throw erro;
    } finally {
      pedido.enviando = false;
      if (vigente(pedido)) definirEnvio(null);
    }
  }

  async function aceitarConvite(encontroId: string): Promise<boolean> {
    const pedido = pedidos.current;
    if (pedido === null || !vigente(pedido) || pedido.enviando) return false;
    const chave = pedido.aceites.get(encontroId) ?? novaChaveDeIdempotencia();
    pedido.aceites.set(encontroId, chave);
    pedido.enviando = true;
    definirEnvio(id);
    try {
      const entrada = await aceitarConviteDaConversa(id, encontroId, chave, pedido.controlador.signal);
      if (!vigente(pedido)) return false;
      if (entrada.encontroId !== encontroId) throw new ErroHttp({ status: 200, codigo: "RESPOSTA_INVALIDA" });
      await pedirAssento(entrada.encontroId);
      return vigente(pedido);
    } finally {
      pedido.enviando = false;
      if (vigente(pedido)) definirEnvio(null);
    }
  }

  const marcarLidas = useCallback(
    async (ate: number): Promise<void> => {
      const pedido = pedidos.current;
      const mensagem = cliente.getQueryData<MensagemDaConexao[]>(chaveMensagens(id))?.find((item) => item.seq === ate);
      if (pedido === null || !vigente(pedido) || mensagem === undefined || mensagem.minha) return;
      pedido.leituraPendente = Math.max(pedido.leituraPendente, ate);
      if (pedido.marcando) return;
      pedido.marcando = true;
      try {
        while (pedido.leituraPendente > pedido.leitura && vigente(pedido)) {
          const marco = pedido.leituraPendente;
          await marcarMensagensDaConexao(id, marco, pedido.controlador.signal);
          if (!vigente(pedido)) return;
          pedido.leitura = marco;
          void cliente.invalidateQueries({ queryKey: ["conexoes", "lista"] });
        }
        if (vigente(pedido)) definirFalhaDeLeitura({ id, texto: null });
      } catch (erro) {
        registrarFalha(pedido, erro, true);
      } finally {
        pedido.marcando = false;
      }
    },
    [cliente, id, registrarFalha, vigente],
  );

  const erro = falha.id === id ? falha.texto : null;
  const erroDeLeitura = falhaDeLeitura.id === id ? falhaDeLeitura.texto : null;
  return {
    mensagens: indisponivel ? VAZIAS : (consulta.data ?? VAZIAS),
    carregando: consulta.data === undefined && erro === null && !indisponivel,
    erro: erroDeLeitura ?? erro,
    indisponivel,
    enviando: envio === id,
    recuperar,
    tentarDeNovo: () => {
      const pedido = pedidos.current;
      if (erroDeLeitura !== null && pedido !== null) void marcarLidas(pedido.leituraPendente);
      else recuperar();
    },
    revogar,
    enviar,
    convidar,
    aceitarConvite,
    carregarAnteriores,
    marcarLidas,
    temAnteriores: historico.id === id && historico.temAnteriores,
    carregandoAnteriores: historico.id === id && historico.carregando,
    descartarIntencao: () => {
      if (pedidos.current !== null) pedidos.current.intencao = null;
    },
  };
}
