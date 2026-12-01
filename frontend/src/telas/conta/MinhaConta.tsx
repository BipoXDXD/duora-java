import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState, type MouseEvent, type ReactElement } from "react";
import { Link, useLoaderData, useNavigate } from "react-router";
import { excluirConta, sairDaConta } from "../../api/conta";
import type { Conta } from "../../api/estadoDaConta";
import { ErroHttp } from "../../api/http";
import { DialogoDeConfirmacao } from "../../componentes/DialogoDeConfirmacao";
import { MarcaDoSelo } from "../../componentes/SeloVerificado";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, LINK_DE_ACAO, TITULO_DA_CASCA } from "../../componentes/estilos";
import { CAMINHO_DA_VERIFICACAO } from "../../rotas/caminhosDaCasca";
import { esquecerASessao } from "../../rotas/consultas";
import { situacaoDosAvisos, desativarAvisos, type SituacaoDosAvisos } from "../../notificacao/avisos";
import { esquecerConvitePendente } from "../../rotas/convitePendente";
import { AtivarAvisos } from "../encontrar/AtivarAvisos";
import { CONFIRMAR, MINHA_CONTA } from "./textos";

const ID_DA_FALHA_AO_SAIR = "minha-conta-falha-ao-sair";
const ID_DA_EXCLUSAO = "minha-conta-exclusao";
const ID_DO_PERFIL = "minha-conta-perfil";
const ID_DOS_AVISOS = "minha-conta-avisos";
const ID_DA_FALHA_AO_EXCLUIR = "minha-conta-falha-ao-excluir";

const AVISO_DE_FALHA = "m-0 text-[0.9375rem] leading-[1.45] text-coral";
const PARAGRAFO = "m-0 text-texto-2 text-[1.125rem] leading-[1.5]";

/** O texto da recusa: a conta indisponível tem a mensagem do servidor; o resto, a falha sem resposta. */
function textoDaFalha(erro: Error, falhaSemResposta: string): string {
  if (erro instanceof ErroHttp && erro.codigo === "CONTA_INDISPONIVEL") {
    return erro.mensagem ?? CONFIRMAR.contaIndisponivel;
  }
  return falhaSemResposta;
}

function sessaoJaEncerrada(erro: Error): boolean {
  return erro instanceof ErroHttp && erro.codigo === "NAO_AUTENTICADO";
}

/**
 * A conta da sessão (aguardando verificação ou ativa, pelo guarda da rota): sair e excluir. Excluir
 * pede confirmação num diálogo, um par só de botão e diálogo. Depois de sair ou excluir, a conta sai
 * do cache para não deixar estado logado fantasma. Quem aguarda a verificação recebe o link para
 * ela (página inteira: a verificação vive num documento próprio); a conta verificada mostra o selo, e
 * a conta ativa, a entrada para encontrar alguém, para o perfil e os avisos no navegador. Sair ou
 * excluir também apaga o convite privado guardado neste aparelho e, antes, desinscreve os avisos.
 */
export function MinhaConta(): ReactElement {
  const conta = useLoaderData<Conta>();
  const clienteDeConsulta = useQueryClient();
  const navegar = useNavigate();
  const [dialogoAberto, setDialogoAberto] = useState(false);
  const [excluida, setExcluida] = useState(false);
  const [falhaAoSair, setFalhaAoSair] = useState<string | null>(null);
  const [falhaAoExcluir, setFalhaAoExcluir] = useState<string | null>(null);
  const tituloDaExcluida = useRef<HTMLHeadingElement>(null);
  /** Se os avisos estão ativos neste navegador; null enquanto a leitura não chega. */
  const [avisos, setAvisos] = useState<SituacaoDosAvisos | null>(null);
  const [desativando, setDesativando] = useState(false);
  const desativandoAgora = useRef(false);
  const secaoDosAvisos = useRef<HTMLElement>(null);
  const textoDosAvisos = useRef<HTMLParagraphElement>(null);
  /** A troca veio de um gesto dentro da seção: o foco vai para o novo texto. */
  const focarTextoDosAvisos = useRef(false);
  const ativa = conta.estado === "ATIVA";
  // Trava síncrona, a mesma para sair e excluir: o isPending só chega no render seguinte, e um duplo
  // toque nessa janela mandaria o pedido duas vezes.
  const enviando = useRef(false);

  useEffect(() => {
    if (excluida) {
      tituloDaExcluida.current?.focus();
    }
  }, [excluida]);

  useEffect(() => {
    if (!ativa) {
      return;
    }
    let viva = true;
    situacaoDosAvisos().then(
      (ativos) => {
        if (viva) {
          setAvisos(ativos);
        }
      },
      () => {
        if (viva) {
          setAvisos("inativos");
        }
      },
    );
    return () => {
      viva = false;
    };
  }, [ativa]);

  useEffect(() => {
    if (focarTextoDosAvisos.current) {
      focarTextoDosAvisos.current = false;
      textoDosAvisos.current?.focus();
    }
  }, [avisos]);

  /** O botão que tinha o foco sai de cena; uma concessão que chega depois não mexe no foco. */
  function mudarOsAvisos(ativos: boolean) {
    focarTextoDosAvisos.current = secaoDosAvisos.current?.contains(document.activeElement) ?? false;
    setAvisos(ativos ? "ativos" : "inativos");
  }

  function desativar() {
    if (desativandoAgora.current) {
      return;
    }
    desativandoAgora.current = true;
    setDesativando(true);
    // O navegador se desinscreve mesmo se o DELETE falhar: os avisos param de qualquer jeito.
    void desativarAvisos()
      .catch(() => undefined)
      .then(() => {
        desativandoAgora.current = false;
        setDesativando(false);
        mudarOsAvisos(false);
      });
  }

  function esquecerAConta() {
    esquecerASessao(clienteDeConsulta);
    esquecerConvitePendente();
  }

  function irParaEntrar() {
    esquecerAConta();
    void navegar("/entrar", { replace: true });
  }

  /**
   * Desinscreve os avisos deste navegador enquanto a sessão ainda vale (o DELETE pede a sessão) e só
   * então segue. A falha nos avisos não segura a saída nem a exclusão; o navegador se desinscreve de
   * qualquer jeito, então a seção já mostra os avisos inativos.
   */
  async function desinscreverAntes(acao: () => Promise<void>): Promise<void> {
    await desativarAvisos().catch(() => undefined);
    setAvisos((atual) => (atual === "ativos" ? "inativos" : atual));
    await acao();
  }

  const saida = useMutation({
    mutationFn: () => desinscreverAntes(sairDaConta),
    // A trava segue fechada até a navegação.
    onSuccess: irParaEntrar,
    onError: (erro) => {
      // Sem sessão (expirou, ou saiu em outra aba), o efeito de sair já aconteceu.
      if (sessaoJaEncerrada(erro)) {
        irParaEntrar();
        return;
      }
      enviando.current = false;
      setFalhaAoSair(textoDaFalha(erro, MINHA_CONTA.falhaAoSair));
    },
  });

  const exclusao = useMutation({
    mutationFn: () => desinscreverAntes(excluirConta),
    // O 204 já expirou o cookie; a trava segue fechada, a tela muda de vez.
    onSuccess: () => {
      esquecerAConta();
      setExcluida(true);
    },
    onError: (erro) => {
      if (sessaoJaEncerrada(erro)) {
        irParaEntrar();
        return;
      }
      enviando.current = false;
      // Fechar devolve o foco ao botão Excluir conta, que aponta para o aviso.
      setDialogoAberto(false);
      setFalhaAoExcluir(textoDaFalha(erro, MINHA_CONTA.falhaAoExcluir));
    },
  });

  function sair() {
    if (enviando.current) {
      return;
    }
    enviando.current = true;
    setFalhaAoSair(null);
    saida.mutate();
  }

  function confirmarExclusao() {
    if (enviando.current) {
      return;
    }
    enviando.current = true;
    setFalhaAoExcluir(null);
    exclusao.mutate();
  }

  if (excluida) {
    return (
      <>
        <title>{MINHA_CONTA.tituloDaAbaExcluida}</title>
        <h1
          ref={tituloDaExcluida}
          tabIndex={-1}
          className={`${TITULO_DA_CASCA} focus:not-focus-visible:[outline:none]`}
        >
          {MINHA_CONTA.tituloExcluida}
        </h1>
        {/* Página inteira: o terraço não é rota da casca. */}
        <a href="/" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
          {MINHA_CONTA.voltarAoTerraco}
        </a>
      </>
    );
  }

  const saindo = saida.isPending || saida.isSuccess;
  const excluindo = exclusao.isPending;
  // Com o diálogo fechado à força no meio da exclusão, o Sair fica à vista: aparece indisponível.
  const sairIndisponivel = saindo || excluindo;

  function abrirODialogo(evento: MouseEvent<HTMLButtonElement>) {
    if (saindo) {
      return;
    }
    // O Safari e o Firefox do macOS não focam o botão no clique; o diálogo devolve o foco a quem o
    // tinha ao abrir.
    evento.currentTarget.focus();
    setDialogoAberto(true);
  }

  return (
    <>
      <title>{MINHA_CONTA.tituloDaAba}</title>
      <h1 className={TITULO_DA_CASCA}>{MINHA_CONTA.titulo}</h1>
      {conta.estado === "AGUARDANDO_VERIFICACAO" && (
        <div className="mt-(--e-4) grid gap-(--e-2) justify-items-start">
          <p className={PARAGRAFO}>{MINHA_CONTA.faltaConfirmar}</p>
          <a href={CAMINHO_DA_VERIFICACAO} className={LINK_DE_ACAO}>
            {MINHA_CONTA.confirmarIdade}
          </a>
        </div>
      )}
      {conta.verificada && (
        <div className="mt-(--e-4) flex items-start gap-(--e-3)">
          <MarcaDoSelo />
          <div className="grid gap-(--e-1)">
            <p className="m-0 font-semibold text-[1.125rem] leading-[1.25]">{MINHA_CONTA.selo}</p>
            <p className="m-0 text-texto-2 leading-[1.5]">{MINHA_CONTA.descricaoDoSelo}</p>
          </div>
        </div>
      )}
      {conta.estado === "ATIVA" && (
        <Link to="/encontrar" className={`mt-(--e-6) ${LINK_DE_ACAO}`}>
          {MINHA_CONTA.encontrar}
        </Link>
      )}
      {conta.estado === "ATIVA" && (
        <section aria-labelledby={ID_DO_PERFIL} className="mt-(--e-6) grid gap-(--e-1) justify-items-start">
          <h2 id={ID_DO_PERFIL} className="m-0 font-titulo font-semibold text-[1.375rem] leading-[1.2]">
            {MINHA_CONTA.tituloDoPerfil}
          </h2>
          <Link to="/perfil" className={LINK_DE_ACAO}>
            {MINHA_CONTA.meuPerfil}
          </Link>
          <Link to="/perfil/preferencias" className={LINK_DE_ACAO}>
            {MINHA_CONTA.preferencias}
          </Link>
        </section>
      )}
      {ativa && avisos !== "desligados" && (
        <section
          ref={secaoDosAvisos}
          aria-labelledby={ID_DOS_AVISOS}
          className="mt-(--e-6) grid gap-(--e-2) justify-items-start"
        >
          <h2 id={ID_DOS_AVISOS} className="m-0 font-titulo font-semibold text-[1.375rem] leading-[1.2]">
            {MINHA_CONTA.tituloDosAvisos}
          </h2>
          {avisos !== null && (
            <>
              <p
                ref={textoDosAvisos}
                tabIndex={-1}
                className="m-0 text-texto-2 leading-[1.5] max-w-[46ch] focus:not-focus-visible:[outline:none]"
              >
                {avisos === "ativos" ? MINHA_CONTA.avisosAtivos : MINHA_CONTA.avisosInativos}
              </p>
              {avisos === "ativos" ? (
                <button
                  type="button"
                  className={BOTAO_SECUNDARIO_SEM_MARGEM}
                  aria-disabled={desativando ? true : undefined}
                  onClick={desativar}
                >
                  {MINHA_CONTA.desativarAvisos}
                </button>
              ) : (
                <AtivarAvisos aoMudar={mudarOsAvisos} />
              )}
            </>
          )}
        </section>
      )}
      <div className="mt-(--e-6) grid gap-(--e-2)">
        <button
          type="button"
          className={BOTAO_SECUNDARIO_SEM_MARGEM}
          aria-disabled={sairIndisponivel ? true : undefined}
          aria-describedby={falhaAoSair === null ? undefined : ID_DA_FALHA_AO_SAIR}
          onClick={sair}
        >
          {saindo ? MINHA_CONTA.saindo : MINHA_CONTA.sair}
        </button>
        <p className={AVISO_DE_FALHA} id={ID_DA_FALHA_AO_SAIR} role="alert">
          {falhaAoSair ?? ""}
        </p>
      </div>
      <section
        aria-labelledby={ID_DA_EXCLUSAO}
        className="mt-(--e-8) pt-(--e-6) border-t border-noite-700 grid gap-(--e-3)"
      >
        <h2 id={ID_DA_EXCLUSAO} className="m-0 font-titulo font-semibold text-[1.375rem] leading-[1.2]">
          {MINHA_CONTA.tituloDaExclusao}
        </h2>
        <p className="m-0 text-texto-2 leading-[1.5]">{MINHA_CONTA.avisoDaExclusao}</p>
        <button
          type="button"
          className={`justify-self-start ${BOTAO_PERIGO}`}
          aria-disabled={saindo ? true : undefined}
          aria-describedby={falhaAoExcluir === null ? undefined : ID_DA_FALHA_AO_EXCLUIR}
          onClick={abrirODialogo}
        >
          {MINHA_CONTA.excluir}
        </button>
        <p className={AVISO_DE_FALHA} id={ID_DA_FALHA_AO_EXCLUIR} role="alert">
          {falhaAoExcluir ?? ""}
        </p>
      </section>
      <DialogoDeConfirmacao
        aberto={dialogoAberto}
        titulo={MINHA_CONTA.tituloDoDialogo}
        texto={MINHA_CONTA.textoDoDialogo}
        acao={excluindo ? MINHA_CONTA.excluindo : MINHA_CONTA.excluir}
        aoConfirmar={confirmarExclusao}
        aoCancelar={() => {
          setDialogoAberto(false);
        }}
        enviando={excluindo}
      />
    </>
  );
}
