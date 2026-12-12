import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { Link } from "react-router";
import { criarConvite } from "../../api/encontros";
import { ErroHttp, novaChaveDeIdempotencia } from "../../api/http";
import {
  BOTAO_PRIMARIO,
  DICA,
  LINK_DE_ACAO,
  ROTULO,
  FOCAVEL_POR_SCRIPT,
  TITULO_DA_CASCA,
} from "../../componentes/estilos";
import { LINK_DE_SAIDA } from "../../componentes/estilosDaCasca";
import { consultaDosCenariosDoConvite } from "../../rotas/consultas";
import { useFocoNaChegada } from "../../rotas/useFocoNaChegada";
import { textoDeEspera } from "../conta/textos";
import { CRIAR_CONVITE as TEXTOS, JA_EM_ENCONTRO_NO_CONVITE, nomeDoCenario, SESSAO_EXPIRADA } from "./textos";

const ID_DA_DICA_DO_SORTEIO = "criar-convite-dica-sorteio";

const PARAGRAFO = "m-0 text-texto-2 text-[1.125rem] leading-[1.5] max-w-[60ch]";
const GRUPO = "m-0 p-0 min-w-0 border-0";
const LEGENDA = `${ROTULO} p-0 mb-(--e-2)`;
const OPCAO = "flex items-center gap-(--e-3) min-h-[44px] leading-[1.45] cursor-pointer";
const MARCA = "size-5 flex-none accent-ambar cursor-pointer";
const ALERTA = "m-0 text-[0.9375rem] leading-[1.45] text-coral empty:hidden focus:[outline:none]";

interface Falha {
  texto: string;
  /** JA_EM_ENCONTRO: a falha oferece a volta ao encontro em andamento. */
  jaEmEncontro: boolean;
}

function falhaDe(erro: Error): Falha {
  const falha = (texto: string): Falha => ({ texto, jaEmEncontro: false });
  if (!(erro instanceof ErroHttp) || erro.transitorio) {
    return falha(TEXTOS.falha);
  }
  switch (erro.codigo) {
    case "LIMITE_DE_CONTA_NOVA":
      return falha(TEXTOS.limiteDeContaNova);
    case "CENARIO_INVALIDO":
      return falha(TEXTOS.cenarioInvalido);
    case "JA_EM_ENCONTRO":
      return { texto: JA_EM_ENCONTRO_NO_CONVITE.texto, jaEmEncontro: true };
    case "LIMITE_DE_TAXA":
      return falha(textoDeEspera(erro.tentarDeNovoEmSegundos ?? 60));
    default:
      return falha(erro.mensagem ?? TEXTOS.falha);
  }
}

interface Props {
  /** O encontro é o terraço, fora da casca: a carga é da página inteira. */
  navegarParaPagina?: (url: string) => void;
}

/**
 * Cria o convite do encontro privado. Com mais de um cenário, a pessoa escolhe um ou deixa sortear
 * (o padrão); com um só, ele aparece escrito. Criado o convite, abre o encontro com a sessão da conta,
 * onde fica o link para copiar. A chave de idempotência vale para uma escolha: a nova tentativa
 * depois de uma falha de rede não abre um segundo convite.
 */
export function CriarConvite({
  navegarParaPagina = (url) => {
    location.assign(url);
  },
}: Props): ReactElement {
  const clienteDeConsulta = useQueryClient();
  const { data: cenarios } = useSuspenseQuery({ ...consultaDosCenariosDoConvite, refetchOnMount: false });
  // null deixa o servidor sortear.
  const [escolha, setEscolha] = useState<string | null>(null);
  const [falha, setFalha] = useState<Falha | null>(null);
  const chave = useRef(novaChaveDeIdempotencia());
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
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);

  const criar = useMutation({
    mutationFn: async (cenario: string | null) => {
      await criarConvite(cenario, chave.current);
    },
    onSuccess: () => {
      if (montada.current) navegarParaPagina("/encontro");
    },
    onError: (erro) => {
      if (!montada.current) return;
      if (erro instanceof ErroHttp && erro.status === 401) {
        setSessaoExpirada(true);
        setFalha({ texto: SESSAO_EXPIRADA.texto, jaEmEncontro: false });
        return;
      }
      emVoo.current = false;
      setFalha(falhaDe(erro));
      if (erro instanceof ErroHttp && erro.codigo === "CENARIO_INVALIDO") {
        escolher(null);
        void clienteDeConsulta.invalidateQueries({ queryKey: consultaDosCenariosDoConvite.queryKey, exact: true });
      }
    },
  });

  useEffect(() => {
    if (falha !== null) {
      alerta.current?.focus();
    }
  }, [falha]);

  function escolher(cenario: string | null) {
    setEscolha(cenario);
    chave.current = novaChaveDeIdempotencia();
  }

  // Depois do sucesso o botão segue indisponível: a página está trocando.
  const indisponivel = sessaoExpirada || criar.isPending || criar.isSuccess;

  function enviar() {
    // Indisponível fica no foco e na leitura, mas ignora o clique.
    if (indisponivel || emVoo.current) {
      return;
    }
    emVoo.current = true;
    setFalha(null);
    criar.mutate(cenarios.some((cenario) => cenario.id === escolha) ? escolha : null);
  }

  return (
    <>
      <title>{TEXTOS.tituloDaAba}</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        {TEXTOS.titulo}
      </h1>
      <p className={`mt-(--e-4) mb-0 ${PARAGRAFO}`}>{TEXTOS.explicacao}</p>
      <div className="mt-(--e-6) grid gap-(--e-4)">
        {cenarios.length > 1 ? (
          <fieldset className={GRUPO}>
            <legend className={LEGENDA}>{TEXTOS.legenda}</legend>
            <label className={OPCAO}>
              <input
                className={MARCA}
                type="radio"
                name="cenario"
                value=""
                checked={escolha === null}
                onChange={() => {
                  escolher(null);
                }}
                aria-describedby={ID_DA_DICA_DO_SORTEIO}
              />
              {TEXTOS.sortear}
            </label>
            <p className={`${DICA} ml-[calc(1.25rem+var(--e-3))] mb-(--e-2)`} id={ID_DA_DICA_DO_SORTEIO}>
              {TEXTOS.dicaDoSorteio}
            </p>
            {cenarios.map((cenario) => (
              <label key={cenario.id} className={OPCAO}>
                <input
                  className={MARCA}
                  type="radio"
                  name="cenario"
                  value={cenario.id}
                  checked={escolha === cenario.id}
                  onChange={() => {
                    escolher(cenario.id);
                  }}
                />
                {nomeDoCenario(cenario.id, cenario.nome)}
              </label>
            ))}
          </fieldset>
        ) : (
          cenarios[0] !== undefined && (
            <p className={PARAGRAFO}>{TEXTOS.cenarioUnico(nomeDoCenario(cenarios[0].id, cenarios[0].nome))}</p>
          )
        )}
        <button
          type="button"
          className={`${BOTAO_PRIMARIO} justify-self-start`}
          aria-disabled={indisponivel ? true : undefined}
          onClick={enviar}
        >
          {criar.isPending || criar.isSuccess ? TEXTOS.criando : TEXTOS.criar}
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
      <Link to="/encontrar" className={`mt-(--e-7) ${LINK_DE_SAIDA}`}>
        {TEXTOS.voltar}
      </Link>
    </>
  );
}
