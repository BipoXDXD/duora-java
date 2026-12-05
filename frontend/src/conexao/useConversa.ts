import { useQuery, useQueryClient, type QueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useRef, useState } from "react";
import {
  analisarConexaoDesfeita,
  analisarReferenciaDaConexao,
  enviarMensagemDaConexao,
  listarMensagensDaConexao,
  marcarMensagensDaConexao,
  obterPerfilDaConexao,
  type ConexaoResumo,
  type MensagemDaConexao,
} from "../api/conexoes";
import { ErroHttp, novaChaveDeIdempotencia } from "../api/http";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";

const VAZIAS: MensagemDaConexao[] = [];
const chaveIndisponivel = (id: string) => ["conexoes", "indisponiveis", id];
const chaveMensagens = (id: string) => ["conexoes", id, "mensagens"];

export function conexaoIndisponivel(cliente: QueryClient, id: string): boolean {
  return cliente.getQueryData<boolean>(chaveIndisponivel(id)) === true;
}

/** A lápide não contém dados privados e impede GETs tardios de recriarem qualquer cache do vínculo. */
export function invalidarConexao(cliente: QueryClient, id: string): void {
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
    void pedido.recuperar();
    return () => {
      pararAoEsquecer();
      pedido.controlador.abort();
      geracao.current += 1;
    };
  }, [cliente, id, indisponivel, incorporar, registrarFalha, vigente]);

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
    carregarAnteriores,
    marcarLidas,
    temAnteriores: historico.id === id && historico.temAnteriores,
    carregandoAnteriores: historico.id === id && historico.carregando,
    descartarIntencao: () => {
      if (pedidos.current !== null) pedidos.current.intencao = null;
    },
  };
}
