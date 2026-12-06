import { useEffect, useRef, useState, type ReactElement } from "react";
import { obterVersoesLegais } from "../api/legal";
import { FOCAVEL_POR_SCRIPT, LINK_DE_ACAO, TITULO_DA_CASCA } from "../componentes/estilos";
import { useFocoNaChegada } from "../rotas/useFocoNaChegada";
import { CONFIRMAR, ERRO_DA_CONTA } from "../telas/conta/textos";
import { lerContaIndisponivel, type SituacaoContaIndisponivel } from "./estadoIndisponivel";

const PARAGRAFO = "mt-(--e-4) mb-0 text-texto-2 text-[1.125rem] leading-[1.5]";

const CONTA_INDISPONIVEL = {
  suspensaBase: "Sua conta está suspensa enquanto analisamos uma denúncia.",
  suspensaContato: (contato: string): string =>
    `Sua conta está suspensa enquanto analisamos uma denúncia. Se tiver dúvidas, escreva para ${contato}.`,
  banida: "Sua conta foi encerrada por violar os termos de uso.",
  motivo: (motivo: string): string => `Motivo: ${motivo}`,
  revisao: "Enviamos ao seu e-mail um link para pedir revisão.",
  revisaoComContato: (contato: string): string =>
    `Enviamos ao seu e-mail um link para pedir revisão. Se achar que foi um engano, escreva para ${contato}.`,
} as const;

export interface PropsContaIndisponivelTela {
  situacao?: SituacaoContaIndisponivel;
  motivo?: string;
  mensagemFallback?: string;
  /** Quando informado (ex.: pelo cache de `consultaDasVersoesLegais`), evita novo fetch. */
  contato?: string | null;
  /** Quando true, não recorre ao sessionStorage se `situacao` vier indefinida (ex.: ErrorBoundary). */
  deErro?: boolean;
}

/**
 * Tela pública neutra exibida quando a conta foi suspensa ou banida (403 `CONTA_INDISPONIVEL`
 * ou evento SSE `moderacao.conta`). Nunca oferece links para rotas protegidas.
 */
export function ContaIndisponivelTela({
  situacao: situacaoProp,
  motivo: motivoProp,
  mensagemFallback,
  contato: contatoProp,
  deErro = false,
}: PropsContaIndisponivelTela): ReactElement {
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);

  const armazenado = deErro || situacaoProp !== undefined ? undefined : lerContaIndisponivel();
  const situacao = situacaoProp ?? armazenado?.situacao;
  const motivo = motivoProp ?? armazenado?.motivo;

  const [contatoCarregado, definirContatoCarregado] = useState<string | null>(null);
  const precisaBuscarContato = contatoProp === undefined && (situacao === "SUSPENSA" || situacao === "BANIDA");

  useEffect(() => {
    if (!precisaBuscarContato) {
      return;
    }
    let montado = true;
    obterVersoesLegais().then(
      (versoes) => {
        if (montado) {
          definirContatoCarregado(versoes.contato);
        }
      },
      () => undefined,
    );
    return () => {
      montado = false;
    };
  }, [precisaBuscarContato]);

  const contato = contatoProp !== undefined ? contatoProp : contatoCarregado;

  return (
    <>
      <title>{ERRO_DA_CONTA.tituloDaAbaIndisponivel}</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        {ERRO_DA_CONTA.tituloIndisponivel}
      </h1>
      {situacao === "SUSPENSA" ? (
        <p className={PARAGRAFO}>
          {contato !== null ? CONTA_INDISPONIVEL.suspensaContato(contato) : CONTA_INDISPONIVEL.suspensaBase}
        </p>
      ) : situacao === "BANIDA" ? (
        <>
          <p className={PARAGRAFO}>{CONTA_INDISPONIVEL.banida}</p>
          {motivo !== undefined && <p className={PARAGRAFO}>{CONTA_INDISPONIVEL.motivo(motivo)}</p>}
          <p className={PARAGRAFO}>
            {contato !== null ? CONTA_INDISPONIVEL.revisaoComContato(contato) : CONTA_INDISPONIVEL.revisao}
          </p>
        </>
      ) : (
        <p className={PARAGRAFO}>{mensagemFallback ?? CONFIRMAR.contaIndisponivel}</p>
      )}
      <a href="/" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
        {ERRO_DA_CONTA.voltarAoTerraco}
      </a>
    </>
  );
}
