import { type ReactElement, useEffect, useRef, useState } from "react";
import { analisarConexaoCriada, enviarDecisao, type EstadoDecisao, type RespostaDecisao } from "../api/decisao";
import { obterSituacaoFeedback } from "../api/feedback";
import { ErroHttp, novaChaveDeIdempotencia } from "../api/http";
import {
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  ERRO_DE_CAMPO,
  FOCAVEL_POR_SCRIPT,
  LINK_DE_ACAO,
  TITULO_DA_CASCA,
} from "../componentes/estilos";
import { canal, type Canal } from "../eventos/canal";
import { useEvento } from "../eventos/useEvento";
import { AcoesDeSeguranca } from "../moderacao/AcoesDeSeguranca";
import { FeedbackTela } from "../piloto/FeedbackTela";

export interface PropsDecisaoTela {
  encontroId: string;
  apelido: string;
  inicial: EstadoDecisao;
  canalEventos?: Canal;
  aoSair?: () => void;
  aoConcluirModeracao?: (tipo: "denuncia" | "bloqueio") => void;
}

/**
 * Decisão privada pós-encontro: qualquer escolha recebe exatamente o mesmo texto de espera, sem
 * jamais revelar se a outra pessoa aceitou ou recusou.
 */
export function DecisaoTela({
  encontroId,
  apelido,
  inicial,
  canalEventos = canal,
  aoSair,
  aoConcluirModeracao,
}: PropsDecisaoTela): ReactElement {
  const [respostaLocal, definirRespostaLocal] = useState<RespostaDecisao | null>(inicial.minhaResposta);
  const [conectada, definirConectada] = useState(false);
  const [enviando, definirEnviando] = useState(false);
  const [erro, definirErro] = useState("");
  const [podeEnviarFeedback, definirPodeEnviarFeedback] = useState(false);
  const [feedbackDispensado, definirFeedbackDispensado] = useState(false);
  const chaveRef = useRef<string | null>(null);
  const tituloRef = useRef<HTMLHeadingElement>(null);

  const decidiu = respostaLocal !== null || conectada;

  useEffect(() => {
    if (!decidiu) {
      return;
    }
    const controlador = new AbortController();
    let ativo = true;
    obterSituacaoFeedback(encontroId, controlador.signal).then(
      (situacao) => {
        if (ativo) {
          definirPodeEnviarFeedback(situacao.pode);
        }
      },
      () => {
        if (ativo) {
          definirPodeEnviarFeedback(false);
        }
      },
    );
    return () => {
      ativo = false;
      controlador.abort();
    };
  }, [decidiu, encontroId]);

  useEvento<unknown>(
    "conexao.criada",
    (dados) => {
      if (analisarConexaoCriada(dados) !== null) {
        definirConectada(true);
      }
    },
    canalEventos,
  );

  async function escolher(escolha: RespostaDecisao) {
    if (enviando) {
      return;
    }
    definirEnviando(true);
    definirErro("");
    chaveRef.current ??= novaChaveDeIdempotencia();
    try {
      await enviarDecisao(encontroId, escolha, chaveRef.current);
      definirRespostaLocal(escolha);
    } catch (e) {
      chaveRef.current = null;
      if (e instanceof ErroHttp && e.mensagem) {
        definirErro(e.mensagem);
      } else {
        definirErro("Não foi possível registrar sua resposta agora. Tente de novo.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <section className="grid gap-(--e-6)" aria-labelledby="decisao-titulo">
      <AcoesDeSeguranca
        contexto={{ tipo: "ENCONTRO", id: encontroId }}
        apelido={apelido}
        confirmarSaida={false}
        aoSair={
          aoSair ??
          (() => {
            window.location.assign("/encontrar");
          })
        }
        aoDenunciar={() => {
          aoConcluirModeracao?.("denuncia");
        }}
        aoBloquear={() => {
          aoConcluirModeracao?.("bloqueio");
        }}
      />

      {conectada ? (
        <div className="grid gap-(--e-3)" role="status" aria-live="polite">
          <h1 id="decisao-titulo" ref={tituloRef} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
            Vocês se conectaram.
          </h1>
          <p className="m-0 text-texto-2 text-[1.125rem] leading-[1.5]">{apelido} agora faz parte das suas conexões.</p>
          <a href="/conexoes" className={LINK_DE_ACAO}>
            Ver conexões
          </a>
        </div>
      ) : respostaLocal !== null ? (
        <div className="grid gap-(--e-3)" role="status" aria-live="polite">
          <h1 id="decisao-titulo" ref={tituloRef} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
            Quer continuar a conversa com {apelido}?
          </h1>
          <p className="m-0 text-marfim text-[1.125rem] leading-[1.5]">
            Resposta registrada. Se for mútuo, {apelido} aparece nas suas conexões.
          </p>
        </div>
      ) : (
        <div className="grid gap-(--e-5)">
          <h1 id="decisao-titulo" ref={tituloRef} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
            Quer continuar a conversa com {apelido}?
          </h1>
          <div className="grid gap-(--e-3) justify-items-start">
            <button
              type="button"
              className={BOTAO_PRIMARIO}
              aria-disabled={enviando ? true : undefined}
              onClick={() => {
                void escolher("SIM");
              }}
            >
              Sim, quero me conectar
            </button>
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-disabled={enviando ? true : undefined}
              onClick={() => {
                void escolher("NAO");
              }}
            >
              Agora não
            </button>
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-disabled={enviando ? true : undefined}
              onClick={() => {
                void escolher("OUTRO_ENCONTRO");
              }}
            >
              Topo outro encontro antes de decidir
            </button>
          </div>
          <p role="alert" aria-live="polite" className={ERRO_DE_CAMPO}>
            {erro}
          </p>
        </div>
      )}

      {decidiu && podeEnviarFeedback && !feedbackDispensado && (
        <FeedbackTela
          encontroId={encontroId}
          aoPular={() => {
            definirFeedbackDispensado(true);
          }}
        />
      )}
    </section>
  );
}
