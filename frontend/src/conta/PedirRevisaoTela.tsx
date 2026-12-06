import { useEffect, useId, useRef, useState, type ReactElement, type SubmitEvent } from "react";
import { ErroHttp } from "../api/http";
import { enviarRecurso } from "../api/recursos";
import {
  BOTAO_PRIMARIO,
  CAMPO,
  DICA,
  ENTRADA_DE_TEXTO,
  ERRO_DE_CAMPO,
  FOCAVEL_POR_SCRIPT,
  LINK_DE_ACAO,
  ROTULO,
  TEXTO_SECUNDARIO,
  TITULO_DA_CASCA,
} from "../componentes/estilos";
import { useFocoNaChegada } from "../rotas/useFocoNaChegada";
import { textoDeEspera } from "../telas/conta/textos";

const LIMITE_TEXTO = 1000;
const NULO = "\u0000";

const RECURSO = {
  titulo: "Pedir revisão",
  tituloDaAba: "Pedir revisão · Duora",
  semToken: "Este link está incompleto ou é inválido. Abra o link completo enviado para o seu e-mail.",
  instrucao: "Explique por que você acha que o encerramento da conta deve ser revisto.",
  rotuloDoTexto: "Seu pedido de revisão",
  ajudaDoTexto: "De 1 a 1000 caracteres.",
  enviar: "Enviar pedido",
  enviando: "Enviando…",
  semTexto: "Escreva o motivo do seu pedido de revisão.",
  textoLongo: "O texto pode ter até 1000 caracteres.",
  indisponivel: "Este link de revisão não é válido ou já expirou.",
  falha: "Não conseguimos enviar seu pedido agora. Tente de novo em instantes.",
  voltarAoTerraco: "Voltar ao terraço",
} as const;

export interface PropsPedirRevisaoTela {
  token: string | null;
}

interface FalhaDoRecurso {
  texto: string;
  final: boolean;
  deCampo: boolean;
}

function contarCodePoints(valor: string): number {
  return Array.from(valor).length;
}

function interpretarErro(erro: unknown): FalhaDoRecurso {
  if (erro instanceof ErroHttp) {
    if (erro.codigo === "RECURSO_INDISPONIVEL") {
      return { texto: erro.mensagem ?? RECURSO.indisponivel, final: true, deCampo: false };
    }
    if (erro.status === 429) {
      return { texto: textoDeEspera(erro.tentarDeNovoEmSegundos ?? 0), final: false, deCampo: false };
    }
    if (erro.status === 422 && erro.mensagem !== null) {
      return { texto: erro.mensagem, final: false, deCampo: true };
    }
  }
  return { texto: RECURSO.falha, final: false, deCampo: false };
}

/**
 * Formulário público de pedido de revisão (`/recurso`) para conta encerrada. O token `#t=...` é
 * extraído e removido da barra de endereço antes do render pelo `tokenDoLink.ts`.
 */
export function PedirRevisaoTela({ token }: PropsPedirRevisaoTela): ReactElement {
  const titulo = useRef<HTMLHeadingElement>(null);
  const campo = useRef<HTMLTextAreaElement>(null);
  const mensagemFinal = useRef<HTMLParagraphElement>(null);
  useFocoNaChegada(titulo);

  const [texto, definirTexto] = useState("");
  const [enviando, definirEnviando] = useState(false);
  const [mensagemSucesso, definirMensagemSucesso] = useState<string | null>(null);
  const [falha, definirFalha] = useState<FalhaDoRecurso | null>(null);
  const enviandoRef = useRef(false);

  const campoId = useId();
  const ajudaId = useId();
  const contadorId = useId();
  const erroCampoId = useId();
  const erroGeralId = useId();

  useEffect(() => {
    if (mensagemSucesso !== null || falha?.final === true) {
      mensagemFinal.current?.focus();
    }
  }, [mensagemSucesso, falha]);

  const aparado = texto.trim();
  const caracteres = contarCodePoints(aparado);
  const erroDeCampo = falha?.deCampo === true ? falha.texto : "";
  const erroGeral = falha !== null && !falha.deCampo && !falha.final ? falha.texto : "";

  async function executarEnvio(tokenDoLink: string, textoLimpo: string): Promise<void> {
    try {
      const resposta = await enviarRecurso(tokenDoLink, textoLimpo);
      definirMensagemSucesso(resposta.mensagem);
    } catch (erro: unknown) {
      definirFalha(interpretarErro(erro));
    } finally {
      enviandoRef.current = false;
      definirEnviando(false);
    }
  }

  function enviar(evento: SubmitEvent<HTMLFormElement>): void {
    evento.preventDefault();
    if (token === null || enviandoRef.current || mensagemSucesso !== null || falha?.final === true) {
      return;
    }
    if (caracteres < 1 || aparado.includes(NULO)) {
      definirFalha({ texto: RECURSO.semTexto, final: false, deCampo: true });
      campo.current?.focus();
      return;
    }
    if (caracteres > LIMITE_TEXTO) {
      definirFalha({ texto: RECURSO.textoLongo, final: false, deCampo: true });
      campo.current?.focus();
      return;
    }
    definirFalha(null);
    enviandoRef.current = true;
    definirEnviando(true);
    void executarEnvio(token, aparado);
  }

  return (
    <>
      <title>{RECURSO.tituloDaAba}</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        {RECURSO.titulo}
      </h1>
      {token === null ? (
        <>
          <p className={`mt-(--e-4) mb-0 ${TEXTO_SECUNDARIO} text-[1.125rem] leading-[1.5]`}>{RECURSO.semToken}</p>
          <a href="/" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
            {RECURSO.voltarAoTerraco}
          </a>
        </>
      ) : mensagemSucesso !== null ? (
        <>
          <p
            ref={mensagemFinal}
            tabIndex={-1}
            role="status"
            className={`mt-(--e-4) mb-0 text-marfim text-[1.125rem] leading-[1.5] ${FOCAVEL_POR_SCRIPT}`}
          >
            {mensagemSucesso}
          </p>
          <a href="/" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
            {RECURSO.voltarAoTerraco}
          </a>
        </>
      ) : falha?.final === true ? (
        <>
          <p
            ref={mensagemFinal}
            tabIndex={-1}
            role="alert"
            className={`mt-(--e-4) mb-0 text-coral text-[1.125rem] leading-[1.5] ${FOCAVEL_POR_SCRIPT}`}
          >
            {falha.texto}
          </p>
          <a href="/" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
            {RECURSO.voltarAoTerraco}
          </a>
        </>
      ) : (
        <>
          <p className={`mt-(--e-4) mb-0 ${TEXTO_SECUNDARIO} text-[1.0625rem] leading-[1.5]`}>{RECURSO.instrucao}</p>
          <form className="mt-(--e-6) grid gap-(--e-4)" noValidate onSubmit={enviar}>
            <div className={CAMPO}>
              <label htmlFor={campoId} className={ROTULO}>
                {RECURSO.rotuloDoTexto}
              </label>
              {/* Sem maxLength: ele mede UTF-16 e o limite do servidor é em caracteres (code points). */}
              <textarea
                ref={campo}
                id={campoId}
                name="texto"
                rows={5}
                value={texto}
                readOnly={enviando}
                aria-describedby={
                  erroDeCampo !== "" ? `${ajudaId} ${contadorId} ${erroCampoId}` : `${ajudaId} ${contadorId}`
                }
                aria-invalid={erroDeCampo !== "" || caracteres > LIMITE_TEXTO ? true : undefined}
                className={`${ENTRADA_DE_TEXTO} resize-y aria-invalid:border-2`}
                onChange={(evento) => {
                  definirTexto(evento.target.value);
                  if (falha !== null) {
                    definirFalha(null);
                  }
                }}
              />
              <div className="flex items-baseline justify-between gap-(--e-3)">
                <p id={ajudaId} className={DICA}>
                  {RECURSO.ajudaDoTexto}
                </p>
                <p
                  id={contadorId}
                  className={`m-0 text-[0.875rem] tabular-nums ${
                    caracteres > LIMITE_TEXTO ? "text-coral" : "text-texto-3"
                  }`}
                >
                  {caracteres} / {LIMITE_TEXTO}
                </p>
              </div>
              <p id={erroCampoId} role={erroDeCampo !== "" ? "alert" : undefined} className={ERRO_DE_CAMPO}>
                {erroDeCampo}
              </p>
            </div>
            <button
              type="submit"
              className={BOTAO_PRIMARIO}
              aria-disabled={enviando ? true : undefined}
              aria-describedby={erroGeral !== "" ? erroGeralId : undefined}
            >
              {enviando ? RECURSO.enviando : RECURSO.enviar}
            </button>
            <p id={erroGeralId} role={erroGeral !== "" ? "alert" : undefined} className={ERRO_DE_CAMPO}>
              {erroGeral}
            </p>
          </form>
        </>
      )}
    </>
  );
}
