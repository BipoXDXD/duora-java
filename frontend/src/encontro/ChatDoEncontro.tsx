import { type ReactElement, type SubmitEvent, useCallback, useEffect, useId, useRef, useState } from "react";
import {
  analisarMensagemEvento,
  type ConsentimentoImagens,
  enviarMensagem,
  listarMensagens,
  type MensagemDoEncontro,
} from "../api/chat";
import { ErroHttp, novaChaveDeIdempotencia } from "../api/http";
import { BOTAO_PRIMARIO, DICA, ENTRADA_DE_TEXTO, ERRO_DE_CAMPO } from "../componentes/estilos";
import type { VisaoImagens } from "../dominio/visao";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";
import { AvisoDeSaida } from "./AvisoDeSaida";
import { ImagemBorrada } from "./ImagemBorrada";
import { ImagensDoEncontro } from "./ImagensDoEncontro";
import { MensagemComLinks } from "./MensagemComLinks";

const LIMITE_CODE_POINTS = 500;
const LIMITE_PAGINA = 100;

export interface PropsDoChatDoEncontro {
  canalEventos?: Canal;
  carregarInicial?: boolean;
  imagens?: VisaoImagens | null;
  aoAtualizarConsentimento?: (novo: ConsentimentoImagens) => void;
  aoDenunciarImagem?: (imagemId: string) => void;
  aoDenunciarMensagem?: (mensagemId: string) => void;
  aoReceberMensagem?: (mensagem: MensagemDoEncontro) => void;
}

function ordenarEDeduplicar(atual: MensagemDoEncontro[], novas: MensagemDoEncontro[]): MensagemDoEncontro[] {
  const porId = new Map<string, MensagemDoEncontro>();
  for (const m of atual) {
    porId.set(m.id, m);
  }
  for (const m of novas) {
    porId.set(m.id, m);
  }
  return [...porId.values()].sort((a, b) => a.seq - b.seq);
}

function contarCodePoints(texto: string): number {
  return Array.from(texto).length;
}

async function buscarPaginasDepois(
  depoisInicial: number,
  sinal: AbortSignal,
  aoLote: (lote: MensagemDoEncontro[]) => void,
): Promise<void> {
  let cursor = depoisInicial;
  for (let pagina = 0; pagina < 1000; pagina += 1) {
    const lote = await listarMensagens(cursor, sinal);
    if (sinal.aborted) {
      return;
    }
    aoLote(lote);
    const ultimo = lote.at(-1);
    if (lote.length < LIMITE_PAGINA || ultimo === undefined || ultimo.seq <= cursor) {
      return;
    }
    cursor = ultimo.seq;
  }
}

/** Chat de texto e imagens do encontro em andamento com SSE, retomada por seq e links com aviso de saída. */
export function ChatDoEncontro({
  canalEventos = canal,
  carregarInicial = true,
  imagens = null,
  aoAtualizarConsentimento,
  aoDenunciarImagem,
  aoDenunciarMensagem,
  aoReceberMensagem,
}: PropsDoChatDoEncontro): ReactElement {
  const [mensagens, definirMensagens] = useState<MensagemDoEncontro[]>([]);
  const [texto, definirTexto] = useState("");
  const [enviando, definirEnviando] = useState(false);
  const [erro, definirErro] = useState<string | null>(null);
  const [linkAberto, definirLinkAberto] = useState<{
    url: string;
    dominio: string;
    mensagemId: string;
    minha: boolean;
  } | null>(null);

  const maiorSeqRef = useRef(0);
  const reconexaoControladorRef = useRef<AbortController | null>(null);
  const chavePendenteRef = useRef<{ texto: string; chave: string } | null>(null);
  const aoReceberRef = useRef(aoReceberMensagem);
  const campoId = useId();
  const erroId = useId();
  const contadorId = useId();

  useEffect(() => {
    aoReceberRef.current = aoReceberMensagem;
  }, [aoReceberMensagem]);

  const mesclar = useCallback((novas: MensagemDoEncontro[]) => {
    if (novas.length === 0) {
      return;
    }
    for (const m of novas) {
      if (m.seq > maiorSeqRef.current) {
        maiorSeqRef.current = m.seq;
      }
    }
    definirMensagens((atual) => ordenarEDeduplicar(atual, novas));
  }, []);

  useEffect(() => {
    if (!carregarInicial) {
      return;
    }
    const controlador = new AbortController();
    void buscarPaginasDepois(0, controlador.signal, mesclar).catch((falha: unknown) => {
      if (!controlador.signal.aborted && falha instanceof ErroHttp) {
        definirErro(falha.mensagem ?? "Não foi possível carregar as mensagens.");
      }
    });
    return () => {
      controlador.abort();
    };
  }, [carregarInicial, mesclar]);

  useEffect(
    () => () => {
      reconexaoControladorRef.current?.abort();
    },
    [],
  );

  useEvento(
    "chat.encontro.mensagem",
    (dados) => {
      const mensagem = analisarMensagemEvento(dados);
      if (mensagem !== null) {
        mesclar([mensagem]);
        aoReceberRef.current?.(mensagem);
      }
    },
    canalEventos,
  );

  useAoReconectar(() => {
    reconexaoControladorRef.current?.abort();
    const controlador = new AbortController();
    reconexaoControladorRef.current = controlador;
    void buscarPaginasDepois(maiorSeqRef.current, controlador.signal, mesclar).catch(() => undefined);
  }, canalEventos);

  const textoAparado = texto.trim();
  const tamanho = contarCodePoints(texto);
  const tamanhoAparado = contarCodePoints(textoAparado);
  const acimaDoLimite = tamanhoAparado > LIMITE_CODE_POINTS;

  async function aoEnviar(evento: SubmitEvent<HTMLFormElement>) {
    evento.preventDefault();
    if (enviando) {
      return;
    }
    if (tamanhoAparado === 0) {
      definirErro("Escreva uma mensagem antes de enviar.");
      return;
    }
    if (acimaDoLimite) {
      definirErro("A mensagem pode ter no máximo 500 caracteres.");
      return;
    }

    const chave =
      chavePendenteRef.current?.texto === textoAparado ? chavePendenteRef.current.chave : novaChaveDeIdempotencia();
    chavePendenteRef.current = { texto: textoAparado, chave };

    definirEnviando(true);
    definirErro(null);
    try {
      const criada = await enviarMensagem(textoAparado, chave);
      chavePendenteRef.current = null;
      definirTexto("");
      mesclar([criada]);
    } catch (falha: unknown) {
      if (falha instanceof ErroHttp) {
        definirErro(falha.mensagem ?? "Não foi possível enviar a mensagem.");
      } else {
        definirErro("Não foi possível enviar a mensagem.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <section aria-label="Conversa" className="grid gap-(--e-4)">
      {mensagens.length === 0 ? (
        <p className={DICA}>Nenhuma mensagem ainda.</p>
      ) : (
        <ul className="m-0 p-0 list-none grid gap-(--e-3)">
          {mensagens.map((mensagem) => (
            <li
              key={mensagem.id}
              data-minha={mensagem.minha ? "true" : "false"}
              className={[
                "p-(--e-3) rounded-(--raio) border",
                mensagem.minha
                  ? "border-ambar/50 bg-noite-900 justify-self-end"
                  : "border-ceu-600 bg-noite-950 justify-self-start",
              ].join(" ")}
            >
              {mensagem.tipo === "IMAGEM" && mensagem.imagem !== null ? (
                <ImagemBorrada imagem={mensagem.imagem} minha={mensagem.minha} aoDenunciar={aoDenunciarImagem} />
              ) : (
                <MensagemComLinks
                  segmentos={mensagem.segmentos}
                  aoClicarLink={(link) => {
                    definirLinkAberto({ ...link, mensagemId: mensagem.id, minha: mensagem.minha });
                  }}
                />
              )}
            </li>
          ))}
        </ul>
      )}

      {imagens !== null && (
        <ImagensDoEncontro
          imagens={imagens}
          aoAtualizarConsentimento={aoAtualizarConsentimento}
          aoEnviarImagem={(criada) => {
            mesclar([criada]);
          }}
        />
      )}

      <form
        className="grid gap-(--e-2)"
        onSubmit={(evento) => {
          void aoEnviar(evento);
        }}
      >
        <label htmlFor={campoId} className="sr-only">
          Mensagem
        </label>
        <textarea
          id={campoId}
          rows={2}
          maxLength={LIMITE_CODE_POINTS}
          value={texto}
          aria-describedby={`${contadorId} ${erroId}`}
          aria-invalid={erro !== null || acimaDoLimite ? true : undefined}
          className={ENTRADA_DE_TEXTO}
          placeholder="Escreva uma mensagem"
          onChange={(evento) => {
            definirTexto(evento.target.value);
            if (erro !== null) {
              definirErro(null);
            }
          }}
        />
        <div className="flex items-center justify-between gap-(--e-3)">
          <span id={contadorId} className={DICA}>
            {tamanho} / {LIMITE_CODE_POINTS}
          </span>
          <button type="submit" className={BOTAO_PRIMARIO} aria-disabled={enviando ? true : undefined}>
            {enviando ? "Enviando…" : "Enviar"}
          </button>
        </div>
        <p id={erroId} role="alert" className={ERRO_DE_CAMPO}>
          {erro ?? ""}
        </p>
      </form>

      <AvisoDeSaida
        link={linkAberto}
        aoFechar={() => {
          definirLinkAberto(null);
        }}
        aoDenunciarLink={
          aoDenunciarMensagem !== undefined && linkAberto !== null && !linkAberto.minha
            ? () => {
                const mensagemId = linkAberto.mensagemId;
                definirLinkAberto(null);
                aoDenunciarMensagem(mensagemId);
              }
            : undefined
        }
      />
    </section>
  );
}
