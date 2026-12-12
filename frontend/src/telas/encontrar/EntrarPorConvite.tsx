import { useMutation } from "@tanstack/react-query";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { Link, useLoaderData } from "react-router";
import { entrarPorConvite } from "../../api/encontros";
import type { Conta } from "../../api/estadoDaConta";
import { ErroHttp, novaChaveDeIdempotencia } from "../../api/http";
import { BOTAO_PRIMARIO, DICA, FOCAVEL_POR_SCRIPT, LINK_DE_ACAO, TITULO_DA_CASCA } from "../../componentes/estilos";
import { CAMINHO_DA_VERIFICACAO } from "../../rotas/caminhosDaCasca";
import type { DadosDoConvite } from "../../rotas/rotas";
import { useFocoNaChegada } from "../../rotas/useFocoNaChegada";
import { ENTRAR_POR_CONVITE as TEXTOS, JA_EM_ENCONTRO_NO_CONVITE, SESSAO_EXPIRADA } from "./textos";

/** Sem Retry-After no 503, a espera padrão do servidor. */
const ESPERA_PADRAO_S = 60;

const PARAGRAFO = "m-0 text-texto-2 text-[1.125rem] leading-[1.5] max-w-[60ch]";
const ALERTA = "m-0 text-[0.9375rem] leading-[1.45] text-coral empty:hidden focus:[outline:none]";

interface Falha {
  texto: string;
  /** JA_EM_ENCONTRO: a falha oferece a volta ao encontro em andamento. */
  jaEmEncontro: boolean;
  /** CAPACIDADE_CHEIA: segundos até o botão voltar a valer. */
  esperaS: number | null;
}

function falhaDe(erro: Error): Falha {
  const falha = (texto: string): Falha => ({ texto, jaEmEncontro: false, esperaS: null });
  if (!(erro instanceof ErroHttp)) {
    return falha(TEXTOS.falha);
  }
  switch (erro.codigo) {
    case "CAPACIDADE_CHEIA":
      return { ...falha(TEXTOS.capacidadeCheia), esperaS: erro.tentarDeNovoEmSegundos ?? ESPERA_PADRAO_S };
    case "CONVITE_INVALIDO":
      return falha(TEXTOS.conviteInvalido);
    case "CONVITE_PROPRIO":
      return falha(TEXTOS.conviteProprio);
    case "JA_EM_ENCONTRO":
      return { ...falha(JA_EM_ENCONTRO_NO_CONVITE.texto), jaEmEncontro: true };
    default:
      return falha(erro.transitorio ? TEXTOS.falha : (erro.mensagem ?? TEXTOS.falha));
  }
}

/** Quem não terminou o cadastro volta para a tela do seu estado; a verificação é outro documento. */
const CADASTRO_DO_ESTADO = {
  PENDENTE: "/cadastro",
  AGUARDANDO_VERIFICACAO: CAMINHO_DA_VERIFICACAO,
} as const satisfies Record<Exclude<Conta["estado"], "ATIVA">, string>;

interface Props {
  /** O encontro é o terraço, fora da casca: a carga é da página inteira. */
  navegarParaPagina?: (url: string) => void;
}

/**
 * A chegada pelo link do convite privado. Abrir a página não gasta o convite: o POST só sai no
 * clique em "Entrar no encontro". Sem conta ativa, a tela explica o próximo passo (o loader já
 * guardou o convite no aparelho). A chave de idempotência vale para o convite da página: a nova
 * tentativa depois de uma falha repete a mesma entrada.
 */
export function EntrarPorConvite({
  navegarParaPagina = (url) => {
    location.assign(url);
  },
}: Props): ReactElement {
  const { conta, convite } = useLoaderData<DadosDoConvite>();
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);
  return (
    <>
      <title>{TEXTOS.tituloDaAba}</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        {TEXTOS.titulo}
      </h1>
      {convite === null ? (
        <p className={`mt-(--e-4) mb-0 ${PARAGRAFO}`}>{TEXTOS.semConvite}</p>
      ) : conta === null ? (
        <>
          <p className={`mt-(--e-4) mb-0 ${PARAGRAFO}`}>{TEXTOS.anonimo}</p>
          <Link to="/entrar" className={`mt-(--e-5) ${LINK_DE_ACAO}`}>
            {TEXTOS.entrarNaConta}
          </Link>
          <p className={`mt-(--e-3) mb-0 ${DICA}`}>{TEXTOS.guardado}</p>
        </>
      ) : conta.estado === "ATIVA" ? (
        <Entrada convite={convite} navegarParaPagina={navegarParaPagina} />
      ) : (
        <>
          <p className={`mt-(--e-4) mb-0 ${PARAGRAFO}`}>{TEXTOS.cadastro}</p>
          {/* Página inteira: a verificação vive num documento próprio. */}
          <a href={CADASTRO_DO_ESTADO[conta.estado]} className={`mt-(--e-5) ${LINK_DE_ACAO}`}>
            {TEXTOS.continuarCadastro}
          </a>
        </>
      )}
    </>
  );
}

function Entrada({
  convite,
  navegarParaPagina,
}: {
  convite: string;
  navegarParaPagina: (url: string) => void;
}): ReactElement {
  const [chave] = useState(() => novaChaveDeIdempotencia());
  const [falha, setFalha] = useState<Falha | null>(null);
  const [esperando, setEsperando] = useState(false);
  // Trava síncrona: o isPending só chega no render seguinte.
  const emVoo = useRef(false);
  const montada = useRef(true);
  const [sessaoExpirada, setSessaoExpirada] = useState(false);
  useEffect(() => {
    montada.current = true;
    return () => {
      montada.current = false;
    };
  }, []);
  const alerta = useRef<HTMLParagraphElement>(null);

  const entrar = useMutation({
    mutationFn: async () => {
      await entrarPorConvite(convite, chave);
    },
    onSuccess: () => {
      if (montada.current) navegarParaPagina("/encontro");
    },
    onError: (erro) => {
      if (!montada.current) return;
      if (erro instanceof ErroHttp && erro.status === 401) {
        setSessaoExpirada(true);
        setFalha({ texto: SESSAO_EXPIRADA.texto, jaEmEncontro: false, esperaS: null });
        return;
      }
      emVoo.current = false;
      const nova = falhaDe(erro);
      setFalha(nova);
      setEsperando(nova.esperaS !== null);
    },
  });

  useEffect(() => {
    if (falha !== null) {
      alerta.current?.focus();
    }
  }, [falha]);

  // Com os encontros cheios, o botão fica indisponível até o Retry-After.
  const esperaS = falha?.esperaS ?? null;
  useEffect(() => {
    if (!esperando || esperaS === null) {
      return;
    }
    const temporizador = setTimeout(() => {
      setEsperando(false);
    }, esperaS * 1000);
    return () => {
      clearTimeout(temporizador);
    };
  }, [esperando, esperaS]);

  const pedindo = entrar.isPending || entrar.isSuccess;
  const indisponivel = sessaoExpirada || pedindo || esperando;

  function enviar() {
    // Indisponível fica no foco e na leitura, mas ignora o clique.
    if (indisponivel || emVoo.current) {
      return;
    }
    emVoo.current = true;
    setFalha(null);
    entrar.mutate();
  }

  return (
    <div className="mt-(--e-4) grid gap-(--e-4)">
      <p className={PARAGRAFO}>{TEXTOS.chamado}</p>
      <button
        type="button"
        className={`${BOTAO_PRIMARIO} justify-self-start`}
        aria-disabled={indisponivel ? true : undefined}
        onClick={enviar}
      >
        {pedindo ? TEXTOS.entrando : TEXTOS.entrar}
      </button>
      <p ref={alerta} tabIndex={-1} className={ALERTA} role="alert">
        {falha?.texto ?? ""}
      </p>
      {sessaoExpirada && (
        <a href="/entrar" className={LINK_DE_ACAO}>
          {SESSAO_EXPIRADA.entrarDeNovo}
        </a>
      )}
      {falha?.jaEmEncontro === true && (
        <a href="/encontro" className={LINK_DE_ACAO}>
          {JA_EM_ENCONTRO_NO_CONVITE.voltar}
        </a>
      )}
    </div>
  );
}
