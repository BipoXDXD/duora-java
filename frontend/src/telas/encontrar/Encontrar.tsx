import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { Link, useLoaderData, useNavigate, useSearchParams } from "react-router";
import { ErroHttp } from "../../api/http";
import type { MeuPerfil } from "../../api/perfil";
import { BOTAO_PRIMARIO, DICA, FOCAVEL_POR_SCRIPT, LINK_DE_ACAO, TITULO_DA_CASCA } from "../../componentes/estilos";
import { LINK_DE_SAIDA, TITULO_DE_SECAO } from "../../componentes/estilosDaCasca";
import { consultaDaFila } from "../../rotas/consultas";
import type { DadosDoEncontrar } from "../../rotas/rotas";
import { useFocoNaChegada } from "../../rotas/useFocoNaChegada";
import { textoDeEspera } from "../conta/textos";
import { entrarNaFilaComPosicao } from "./entrarNaFila";
import { textoDasHorasDePico } from "./liquidez";
import { ENCONTRAR } from "./textos";
import { LinkParaConexoes } from "../../conexao/LinkParaConexoes";
import { canal, type Canal } from "../../eventos/canal";

const ID_DO_PUBLICO = "encontrar-publico";
const ID_DO_PRIVADO = "encontrar-privado";
const ID_DO_BLOQUEIO = "encontrar-bloqueio";

const PARAGRAFO = "m-0 text-texto-2 text-[1.125rem] leading-[1.5] max-w-[46ch]";
const LINK_EM_LINHA = "text-ambar font-semibold underline underline-offset-4 hover:text-ambar-claro";

/** Espera padrão quando o 429 chega sem Retry-After. */
const ESPERA_PADRAO_S = 60;

interface Bloqueio {
  texto: string;
  link: { para: string; nome: string };
}

interface Falha {
  texto: string;
  /** Só no JA_EM_ENCONTRO: o link de volta ao encontro em andamento. */
  voltarAoEncontro: boolean;
}

/** Por que o encontro público não está disponível agora; null quando está. A pausa vem primeiro. */
function bloqueioDo(perfil: MeuPerfil): Bloqueio | null {
  if (perfil.pausada) {
    return { texto: ENCONTRAR.contaPausada, link: { para: "/perfil", nome: ENCONTRAR.meuPerfil } };
  }
  if (perfil.pendencias.includes("PERFIL")) {
    return { texto: ENCONTRAR.perfilPendente, link: { para: "/perfil", nome: ENCONTRAR.meuPerfil } };
  }
  if (perfil.pendencias.includes("DADOS_DE_NAMORO")) {
    return { texto: ENCONTRAR.namoroPendente, link: { para: "/perfil/namoro", nome: ENCONTRAR.dadosDeNamoro } };
  }
  return null;
}

function falhaDe(erro: Error): Falha {
  if (erro instanceof ErroHttp) {
    if (erro.codigo === "JA_EM_ENCONTRO") {
      return { texto: ENCONTRAR.jaEmEncontro, voltarAoEncontro: true };
    }
    if (erro.codigo === "LIMITE_DE_TAXA") {
      return { texto: textoDeEspera(erro.tentarDeNovoEmSegundos ?? ESPERA_PADRAO_S), voltarAoEncontro: false };
    }
    // Outra recusa do servidor (a pausa ou o perfil mudaram em outra aba): a mensagem dele explica.
    if (erro.status >= 400 && erro.status < 500 && erro.mensagem !== null) {
      return { texto: erro.mensagem, voltarAoEncontro: false };
    }
  }
  return { texto: ENCONTRAR.falhaAoEntrar, voltarAoEncontro: false };
}

/**
 * Os dois jeitos de encontrar alguém: o público, pela fila, e o privado, por convite. O público fica
 * à vista mesmo bloqueado (pausa ou perfil incompleto), indisponível e apontando para o que falta; o
 * privado continua aberto com a conta pausada. A recusa ao entrar na fila recebe o foco.
 */
export function Encontrar({ canalEventos = canal }: { canalEventos?: Canal }): ReactElement {
  const { perfil, fila, movimento, localizacao } = useLoaderData<DadosDoEncontrar>();
  const clienteDeConsulta = useQueryClient();
  const navegar = useNavigate();
  const [parametros] = useSearchParams();
  const [falha, setFalha] = useState<Falha | null>(null);
  const aviso = parametros.get("aviso");
  const mensagemAviso =
    aviso === "denuncia" ? ENCONTRAR.denunciaEnviada : aviso === "bloqueio" ? ENCONTRAR.pessoaBloqueada : null;
  const alerta = useRef<HTMLDivElement>(null);
  const titulo = useRef<HTMLHeadingElement>(null);
  // Trava síncrona: o isPending só chega no render seguinte, e um duplo toque mandaria dois pedidos.
  const enviando = useRef(false);

  useFocoNaChegada(titulo);

  useEffect(() => {
    if (falha !== null) {
      alerta.current?.focus();
    }
  }, [falha]);

  const entrada = useMutation({
    mutationFn: () => entrarNaFilaComPosicao(localizacao.consentida),
    // A trava segue fechada até a navegação.
    onSuccess: (estado) => {
      clienteDeConsulta.setQueryData(consultaDaFila.queryKey, estado);
      void navegar("/encontrar/fila");
    },
    onError: (erro) => {
      enviando.current = false;
      setFalha(falhaDe(erro));
    },
  });

  const bloqueio = bloqueioDo(perfil);
  const entrando = entrada.isPending || entrada.isSuccess;
  const indisponivel = bloqueio !== null || entrando;
  const horas = movimento === null ? null : textoDasHorasDePico(movimento.horasDePico);

  // Indisponível, o botão fica no foco e na leitura, mas ignora o clique (o seDisponivel aqui leria
  // a trava durante o render).
  function entrar() {
    if (indisponivel || enviando.current) {
      return;
    }
    enviando.current = true;
    setFalha(null);
    entrada.mutate();
  }

  return (
    <>
      <title>{ENCONTRAR.tituloDaAba}</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
        {ENCONTRAR.titulo}
      </h1>
      {mensagemAviso !== null && (
        <p
          role="status"
          aria-live="polite"
          className="mt-(--e-3) mb-0 rounded-(--raio) border border-verde-agua/50 bg-noite-900 px-(--e-4) py-(--e-3) text-verde-agua"
        >
          {mensagemAviso}
        </p>
      )}

      <section aria-labelledby={ID_DO_PUBLICO} className="mt-(--e-6) grid gap-(--e-3) justify-items-start">
        <h2 id={ID_DO_PUBLICO} className={TITULO_DE_SECAO}>
          {ENCONTRAR.tituloDoPublico}
        </h2>
        <p className={PARAGRAFO}>{ENCONTRAR.explicacaoDoPublico}</p>
        {fila !== null ? (
          <div className="grid gap-(--e-1) justify-items-start">
            <p className="m-0 text-marfim text-[1.0625rem] leading-[1.5]">{ENCONTRAR.jaNaFila}</p>
            <Link to="/encontrar/fila" className={LINK_DE_ACAO}>
              {ENCONTRAR.voltarParaAFila}
            </Link>
          </div>
        ) : (
          <>
            <button
              type="button"
              className={`mt-(--e-2) ${BOTAO_PRIMARIO}`}
              aria-disabled={indisponivel ? true : undefined}
              aria-describedby={bloqueio === null ? undefined : ID_DO_BLOQUEIO}
              onClick={entrar}
            >
              {entrando ? ENCONTRAR.entrando : ENCONTRAR.entrarNaFila}
            </button>
            {bloqueio !== null && (
              <p
                id={ID_DO_BLOQUEIO}
                className="m-0 px-(--e-4) py-(--e-3) border-l-4 border-ambar rounded-(--raio) bg-noite-950 text-marfim leading-[1.5] max-w-[46ch]"
              >
                {bloqueio.texto}{" "}
                <Link to={bloqueio.link.para} className={LINK_EM_LINHA}>
                  {bloqueio.link.nome}
                </Link>
              </p>
            )}
          </>
        )}
        <div
          ref={alerta}
          role="alert"
          tabIndex={-1}
          className="grid gap-(--e-1) justify-items-start text-[0.9375rem] leading-[1.45] text-coral empty:hidden focus:not-focus-visible:[outline:none]"
        >
          {falha !== null && <p className="m-0">{falha.texto}</p>}
          {falha?.voltarAoEncontro === true && (
            // Página inteira: o encontro vive no terraço, fora da casca.
            <a href="/" className={LINK_DE_ACAO}>
              {ENCONTRAR.voltarAoEncontro}
            </a>
          )}
        </div>
        {horas !== null && <p className={DICA}>{horas}</p>}
      </section>

      <section
        aria-labelledby={ID_DO_PRIVADO}
        className="mt-(--e-8) pt-(--e-6) border-t border-noite-700 grid gap-(--e-3) justify-items-start"
      >
        <h2 id={ID_DO_PRIVADO} className={TITULO_DE_SECAO}>
          {ENCONTRAR.tituloDoPrivado}
        </h2>
        <p className={PARAGRAFO}>{ENCONTRAR.explicacaoDoPrivado}</p>
        <Link to="/encontrar/convite" className={LINK_DE_ACAO}>
          {ENCONTRAR.criarConvite}
        </Link>
      </section>

      <footer className="mt-(--e-8) flex flex-wrap gap-(--e-5)">
        <LinkParaConexoes eventos={canalEventos} />
        <Link to="/conta" className={LINK_DE_SAIDA}>
          {ENCONTRAR.minhaConta}
        </Link>
      </footer>
    </>
  );
}
