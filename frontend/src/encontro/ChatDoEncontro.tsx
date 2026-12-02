import { type ReactElement, type SubmitEvent, useCallback, useEffect, useId, useRef, useState } from "react";
import { analisarMensagemEvento, enviarMensagem, listarMensagens, type MensagemDoEncontro } from "../api/chat";
import { ErroHttp } from "../api/http";
import { BOTAO_PRIMARIO, DICA, ENTRADA_DE_TEXTO, ERRO_DE_CAMPO } from "../componentes/estilos";
import { canal, type Canal } from "../eventos/canal";
import { useAoReconectar, useEvento } from "../eventos/useEvento";
import { AvisoDeSaida } from "./AvisoDeSaida";
import { MensagemComLinks } from "./MensagemComLinks";

const LIMITE_CODE_POINTS = 500;

export interface PropsDoChatDoEncontro {
  canalEventos?: Canal;
  carregarInicial?: boolean;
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

/** Chat de texto do encontro em andamento com SSE, retomada por seq e links com aviso de saída. */
export function ChatDoEncontro({ canalEventos = canal, carregarInicial = true }: PropsDoChatDoEncontro): ReactElement {
  const [mensagens, definirMensagens] = useState<MensagemDoEncontro[]>([]);
  const [texto, definirTexto] = useState("");
  const [enviando, definirEnviando] = useState(false);
  const [erro, definirErro] = useState<string | null>(null);
  const [linkAberto, definirLinkAberto] = useState<{ url: string; dominio: string } | null>(null);

  const maiorSeqRef = useRef(0);
  const chavePendenteRef = useRef<{ texto: string; chave: string } | null>(null);
  const campoId = useId();
  const erroId = useId();
  const contadorId = useId();

  const mesclar = useCallback((novas: MensagemDoEncontro[]) => {
    if (novas.length === 0) {
      return;
    }
    definirMensagens((atual) => {
      const combinadas = ordenarEDeduplicar(atual, novas);
      const ultima = combinadas.at(-1);
      if (ultima !== undefined && ultima.seq > maiorSeqRef.current) {
        maiorSeqRef.current = ultima.seq;
      }
      return combinadas;
    });
  }, []);

  useEffect(() => {
    if (!carregarInicial) {
      return;
    }
    const controlador = new AbortController();
    void listarMensagens(0, controlador.signal)
      .then((lista) => {
        if (!controlador.signal.aborted) {
          mesclar(lista);
        }
      })
      .catch((falha: unknown) => {
        if (!controlador.signal.aborted && falha instanceof ErroHttp) {
          definirErro(falha.mensagem ?? "Não foi possível carregar as mensagens.");
        }
      });
    return () => {
      controlador.abort();
    };
  }, [carregarInicial, mesclar]);

  useEvento(
    "chat.encontro.mensagem",
    (dados) => {
      const mensagem = analisarMensagemEvento(dados);
      if (mensagem !== null) {
        mesclar([mensagem]);
      }
    },
    canalEventos,
  );

  useAoReconectar(() => {
    void listarMensagens(maiorSeqRef.current)
      .then((lista) => {
        mesclar(lista);
      })
      .catch(() => undefined);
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
      chavePendenteRef.current?.texto === textoAparado ? chavePendenteRef.current.chave : crypto.randomUUID();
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
              <MensagemComLinks
                segmentos={mensagem.segmentos}
                aoClicarLink={(link) => {
                  definirLinkAberto(link);
                }}
              />
            </li>
          ))}
        </ul>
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
      />
    </section>
  );
}
