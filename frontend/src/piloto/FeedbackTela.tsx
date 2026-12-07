import { type ReactElement, type SyntheticEvent, useId, useRef, useState } from "react";
import { enviarFeedback, type RespostaDeFeedback } from "../api/feedback";
import { ErroHttp, novaChaveDeIdempotencia } from "../api/http";
import { BOTAO_PRIMARIO, BOTAO_TEXTO, ENTRADA_DE_TEXTO, ERRO_DE_CAMPO, ROTULO } from "../componentes/estilos";
import { TITULO_DE_SECAO } from "../componentes/estilosDaCasca";

export interface PropsFeedbackTela {
  encontroId: string;
  aoPular?: () => void;
  aoEnviar?: () => void;
}

interface OpcaoDeResposta {
  valor: RespostaDeFeedback;
  rotulo: string;
}

const OPCOES: OpcaoDeResposta[] = [
  { valor: "SIM", rotulo: "Sim" },
  { valor: "TALVEZ", rotulo: "Talvez" },
  { valor: "NAO", rotulo: "Não" },
];

const LIMITE_COMENTARIO = 500;

/**
 * Cartão pós-encontro calmo e opcional: coleta se a pessoa gostaria de repetir a experiência,
 * com comentário livre opcional de até 500 caracteres e opção de pular a qualquer momento.
 */
export function FeedbackTela({ encontroId, aoPular, aoEnviar }: PropsFeedbackTela): ReactElement | null {
  const [resposta, definirResposta] = useState<RespostaDeFeedback | null>(null);
  const [comentario, definirComentario] = useState("");
  const [enviando, definirEnviando] = useState(false);
  const [enviado, definirEnviado] = useState(false);
  const [pulado, definirPulado] = useState(false);
  const [erro, definirErro] = useState("");
  const chaveRef = useRef<string | null>(null);

  const idPergunta = useId();
  const idComentario = useId();
  const idContador = useId();
  const idErro = useId();

  if (pulado) {
    return null;
  }

  if (enviado) {
    return (
      <section
        aria-label="Agradecimento pelo feedback"
        role="status"
        aria-live="polite"
        className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-2)"
      >
        <p className="m-0 font-titulo text-[1.125rem] font-semibold text-marfim">
          Recebemos sua resposta. Ela ajuda a melhorar o Duora.
        </p>
      </section>
    );
  }

  async function submeter(evento: SyntheticEvent<HTMLFormElement>): Promise<void> {
    evento.preventDefault();
    if (enviando) {
      return;
    }
    if (resposta === null) {
      definirErro("Escolha uma opção antes de enviar.");
      return;
    }
    definirEnviando(true);
    definirErro("");
    chaveRef.current ??= novaChaveDeIdempotencia();
    try {
      await enviarFeedback(encontroId, resposta, comentario, chaveRef.current);
      definirEnviado(true);
      aoEnviar?.();
    } catch (e) {
      chaveRef.current = null;
      if (e instanceof ErroHttp && e.mensagem !== null) {
        definirErro(e.mensagem);
      } else {
        definirErro("Não foi possível registrar seu feedback agora. Tente de novo.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  function pular(): void {
    if (enviando) {
      return;
    }
    definirPulado(true);
    aoPular?.();
  }

  return (
    <section
      aria-labelledby={idPergunta}
      className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-4)"
    >
      <form
        noValidate
        className="grid gap-(--e-4)"
        onSubmit={(evento) => {
          void submeter(evento);
        }}
      >
        <div className="grid gap-(--e-3)">
          <h2 id={idPergunta} className={`${TITULO_DE_SECAO} text-marfim`}>
            Você gostaria de fazer algo assim de novo com alguém?
          </h2>
          <div
            role="radiogroup"
            aria-labelledby={idPergunta}
            aria-describedby={erro !== "" ? idErro : undefined}
            className="grid gap-(--e-2) sm:grid-cols-3"
          >
            {OPCOES.map((opcao) => {
              const selecionada = resposta === opcao.valor;
              return (
                <label
                  key={opcao.valor}
                  className={[
                    "relative flex items-center justify-center gap-(--e-2) min-h-[44px] px-(--e-4) py-(--e-2)",
                    "rounded-(--raio) border font-semibold cursor-pointer select-none",
                    "[transition:background_var(--transicao),border-color_var(--transicao),color_var(--transicao)]",
                    "focus-within:[box-shadow:var(--foco)]",
                    selecionada
                      ? "border-ambar bg-noite-700 text-ambar"
                      : "border-ceu-600 bg-noite-950 text-texto-2 hover:border-ceu-400 hover:text-marfim",
                  ].join(" ")}
                >
                  <input
                    type="radio"
                    name="feedback-resposta"
                    value={opcao.valor}
                    checked={selecionada}
                    disabled={enviando}
                    className="appearance-none absolute inset-0 w-full h-full opacity-0 m-0 cursor-pointer"
                    onChange={() => {
                      chaveRef.current = null;
                      definirResposta(opcao.valor);
                      if (erro !== "") {
                        definirErro("");
                      }
                    }}
                  />
                  <span className="pointer-events-none">{opcao.rotulo}</span>
                </label>
              );
            })}
          </div>
        </div>

        <div className="grid gap-(--e-2)">
          <div className="flex items-baseline justify-between gap-(--e-2)">
            <label htmlFor={idComentario} className={`${ROTULO} text-[0.9375rem] text-texto-2`}>
              Quer contar mais?
            </label>
            <span id={idContador} className="text-[0.8125rem] text-texto-3 tabular-nums" aria-live="polite">
              {String(comentario.length)}/{String(LIMITE_COMENTARIO)}
            </span>
          </div>
          <textarea
            id={idComentario}
            rows={3}
            maxLength={LIMITE_COMENTARIO}
            value={comentario}
            readOnly={enviando}
            aria-describedby={idContador}
            placeholder="Opcional — ajuda a melhorar os próximos encontros."
            className={`${ENTRADA_DE_TEXTO} resize-y`}
            onChange={(evento) => {
              chaveRef.current = null;
              definirComentario(evento.target.value);
            }}
          />
        </div>

        <p id={idErro} role="alert" aria-live="polite" className={ERRO_DE_CAMPO}>
          {erro}
        </p>

        <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
          <button type="submit" className={BOTAO_PRIMARIO} aria-disabled={enviando ? true : undefined}>
            {enviando ? "Enviando…" : "Enviar"}
          </button>
          <button
            type="button"
            className={`${BOTAO_TEXTO} px-(--e-2)`}
            aria-disabled={enviando ? true : undefined}
            onClick={pular}
          >
            Pular
          </button>
        </div>
      </form>
    </section>
  );
}
