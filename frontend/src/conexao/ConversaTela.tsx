import { useEffect, useId, useMemo, useRef, useState, type ReactElement, type SubmitEvent } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { desfazerConexao } from "../api/conexoes";
import { ErroHttp } from "../api/http";
import type { MotivoDenuncia } from "../api/moderacao";
import { DialogoDeConfirmacao } from "../componentes/DialogoDeConfirmacao";
import {
  BOTAO_PERIGO,
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  BOTAO_TEXTO,
  DICA,
  ENTRADA_DE_TEXTO,
  ERRO_DE_CAMPO,
  FOCAVEL_POR_SCRIPT,
  LINK_DE_ACAO,
  TITULO_DA_CASCA,
} from "../componentes/estilos";
import { LINK_DE_SAIDA } from "../componentes/estilosDaCasca";
import { AvisoDeSaida } from "../encontro/AvisoDeSaida";
import { MensagemComLinks } from "../encontro/MensagemComLinks";
import { canal, type Canal } from "../eventos/canal";
import { AcoesDeSeguranca } from "../moderacao/AcoesDeSeguranca";
import { DenunciarDialogo } from "../moderacao/DenunciarDialogo";
import { useFocoNaChegada } from "../rotas/useFocoNaChegada";
import { PainelDeVoz } from "../voz/PainelDeVoz";
import { useChamadaDeVoz } from "../voz/useChamadaDeVoz";
import { useConversa, usePerfilDaConexao } from "./useConversa";
import { PreferenciasDaConversa } from "./PreferenciasDaConversa";
import { ProximoPassoCartao } from "./ProximoPassoCartao";
import { CartaoDeConvite } from "./CartaoDeConvite";

export function ConversaTela({
  conexaoId,
  canalEventos = canal,
  navegarParaPagina = (url: string) => {
    location.assign(url);
  },
}: {
  conexaoId?: string;
  canalEventos?: Canal;
  navegarParaPagina?: (url: string) => void;
}): ReactElement {
  const parametros = useParams();
  const id = conexaoId ?? parametros.id ?? "";
  return <ConversaDaConexao key={id} id={id} eventos={canalEventos} navegarParaPagina={navegarParaPagina} />;
}

function ConversaDaConexao({
  id,
  eventos,
  navegarParaPagina,
}: {
  id: string;
  eventos: Canal;
  navegarParaPagina: (url: string) => void;
}): ReactElement {
  const conversa = useConversa(id, eventos);
  const perfil = usePerfilDaConexao(id, eventos);
  const titulo = useRef<HTMLHeadingElement>(null);
  useFocoNaChegada(titulo);
  if (conversa.indisponivel || perfil.indisponivel)
    return (
      <>
        <title>Conexão indisponível | Duora</title>
        <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT}`}>
          Conexão indisponível
        </h1>
        <p role="status" className={`${DICA} mt-(--e-4)`}>
          Esta conexão não está mais disponível.
        </p>
        <p className="mt-(--e-6) mb-0">
          <Link to="/conexoes" className={LINK_DE_SAIDA}>
            Voltar às conexões
          </Link>
        </p>
      </>
    );
  return (
    <ConteudoDaConversa
      id={id}
      apelido={perfil.data?.apelido}
      conversa={conversa}
      eventos={eventos}
      navegarParaPagina={navegarParaPagina}
    />
  );
}

function ConteudoDaConversa({
  id,
  apelido,
  conversa,
  eventos,
  navegarParaPagina,
}: {
  id: string;
  apelido: string | undefined;
  conversa: ReturnType<typeof useConversa>;
  eventos: Canal;
  navegarParaPagina: (url: string) => void;
}): ReactElement {
  const navegar = useNavigate();
  const titulo = useRef<HTMLHeadingElement>(null);
  const campo = useRef<HTMLTextAreaElement>(null);
  const lista = useRef<HTMLOListElement>(null);
  const saindoRef = useRef(false);
  const [texto, definirTexto] = useState("");
  const [erroDeTexto, definirErroDeTexto] = useState("");
  const [erroDeSaida, definirErroDeSaida] = useState("");
  const [confirmando, definirConfirmando] = useState(false);
  const [saindo, definirSaindo] = useState(false);
  const [denuncia, definirDenuncia] = useState<{ id: string; motivoInicial?: MotivoDenuncia } | null>(null);
  const [denunciada, definirDenunciada] = useState(false);
  const [link, definirLink] = useState<{ url: string; dominio: string; mensagemId: string; minha: boolean } | null>(
    null,
  );
  const campoId = useId();
  const contadorId = useId();
  const erroId = useId();
  useFocoNaChegada(titulo);
  const contextoVoz = useMemo(() => ({ tipo: "CONEXAO" as const, id }), [id]);
  const voz = useChamadaDeVoz(contextoVoz, { canalEventos: eventos });

  const { mensagens, marcarLidas } = conversa;
  useEffect(() => {
    if (typeof IntersectionObserver === "undefined") return;
    const observador = new IntersectionObserver(
      (entradas) => {
        if (document.visibilityState !== "visible") return;
        let maior = 0;
        for (const entrada of entradas) {
          if (entrada.isIntersecting && entrada.intersectionRatio > 0) {
            const seq = Number(entrada.target.getAttribute("data-seq"));
            if (Number.isSafeInteger(seq)) maior = Math.max(maior, seq);
          }
        }
        if (maior > 0) void marcarLidas(maior);
      },
      { threshold: 0 },
    );
    function observar() {
      observador.disconnect();
      if (document.visibilityState === "visible") {
        for (const item of lista.current?.querySelectorAll("[data-recebida]") ?? []) observador.observe(item);
      }
    }
    observar();
    document.addEventListener("visibilitychange", observar);
    return () => {
      observador.disconnect();
      document.removeEventListener("visibilitychange", observar);
    };
  }, [mensagens, marcarLidas]);

  async function enviar(evento: SubmitEvent<HTMLFormElement>) {
    evento.preventDefault();
    if (conversa.enviando || conversa.carregando) return;
    const aparado = texto.trim();
    if (aparado === "" || Array.from(aparado).length > 1000) {
      definirErroDeTexto(
        aparado === "" ? "Escreva uma mensagem antes de enviar." : "A mensagem pode ter no máximo 1000 caracteres.",
      );
      campo.current?.focus();
      return;
    }
    definirErroDeTexto("");
    if (await conversa.enviar(aparado)) {
      definirTexto("");
      campo.current?.focus();
    }
  }

  async function desfazer() {
    if (saindoRef.current) return;
    saindoRef.current = true;
    definirSaindo(true);
    definirErroDeSaida("");
    try {
      await desfazerConexao(id);
      conversa.revogar();
    } catch (erro) {
      if (erro instanceof ErroHttp && erro.status === 404) conversa.revogar();
      else {
        definirConfirmando(false);
        definirErroDeSaida("Não foi possível desfazer a conexão. Tente de novo.");
      }
    } finally {
      saindoRef.current = false;
      definirSaindo(false);
    }
  }

  return (
    <>
      <title>Conversa | Duora</title>
      <h1 ref={titulo} tabIndex={-1} className={`${TITULO_DA_CASCA} ${FOCAVEL_POR_SCRIPT} [overflow-wrap:anywhere]`}>
        {apelido === undefined ? "Conversa" : `Conversa com ${apelido}`}
      </h1>
      <div className="mt-(--e-4) grid gap-(--e-4)">
        <PreferenciasDaConversa id={id} eventos={eventos} />
        <PainelDeVoz
          contexto={contextoVoz}
          apelidoDoOutro={apelido ?? "esta pessoa"}
          canalEventos={eventos}
          chamada={voz}
        />
        <Link to={`/conexoes/${encodeURIComponent(id)}/perfil`} className={LINK_DE_ACAO}>
          Ver perfil
        </Link>
        <AcoesDeSeguranca
          contexto={{ tipo: "CONEXAO", id }}
          apelido={apelido ?? "esta pessoa"}
          confirmarSaida={false}
          clipe={voz.clipe ?? undefined}
          aoRegistrarDenuncia={voz.cortarLocalmente}
          aoSair={() => {
            void navegar("/conexoes");
          }}
          aoBloquear={conversa.revogar}
          aoDenunciar={() => {
            definirDenunciada(true);
          }}
        />
        <button
          type="button"
          className={`${BOTAO_PERIGO} justify-self-start`}
          onClick={() => {
            definirConfirmando(true);
          }}
        >
          Desfazer conexão
        </button>
      </div>
      {denunciada && (
        <p role="status" className={`${DICA} mt-(--e-4)`}>
          Denúncia enviada.
        </p>
      )}
      <ProximoPassoCartao
        id={id}
        eventos={eventos}
        convidar={conversa.convidar}
        ocupado={conversa.enviando}
        aoFechar={() => {
          campo.current?.focus();
        }}
      />
      {conversa.carregando && (
        <p role="status" className={`${DICA} mt-(--e-5)`}>
          Carregando mensagens…
        </p>
      )}
      {conversa.temAnteriores && (
        <button
          type="button"
          className={`${BOTAO_SECUNDARIO_SEM_MARGEM} mt-(--e-5)`}
          aria-disabled={conversa.carregandoAnteriores || undefined}
          onClick={() => {
            void conversa.carregarAnteriores();
          }}
        >
          {conversa.carregandoAnteriores ? "Carregando…" : "Carregar mensagens anteriores"}
        </button>
      )}
      {!conversa.carregando && mensagens.length === 0 && (
        <p className={`${DICA} mt-(--e-5)`}>Nenhuma mensagem ainda.</p>
      )}
      <ol ref={lista} role="list" aria-label="Mensagens" className="mt-(--e-5) mb-0 p-0 list-none grid gap-(--e-3)">
        {mensagens.map((mensagem) => (
          <li
            key={mensagem.id}
            data-seq={mensagem.seq}
            data-recebida={!mensagem.minha ? "true" : undefined}
            className={`max-w-full p-(--e-3) rounded-(--raio) border ${mensagem.minha ? "border-ambar/50 bg-noite-900 justify-self-end" : "border-ceu-600 bg-noite-950 justify-self-start"}`}
          >
            {mensagem.tipo === "TEXTO" ? (
              <MensagemComLinks
                segmentos={mensagem.segmentos}
                aoClicarLink={(clicado) => {
                  definirLink({ ...clicado, mensagemId: mensagem.id, minha: mensagem.minha });
                }}
              />
            ) : (
              <CartaoDeConvite
                id={id}
                mensagem={mensagem}
                eventos={eventos}
                aceitar={conversa.aceitarConvite}
                ocupado={conversa.enviando}
                navegarParaPagina={navegarParaPagina}
              />
            )}
            {!mensagem.minha && (
              <button
                type="button"
                className={`${BOTAO_TEXTO} mt-(--e-2) text-[0.875rem]`}
                onClick={() => {
                  definirDenuncia({ id: mensagem.id });
                }}
              >
                Denunciar mensagem
              </button>
            )}
          </li>
        ))}
      </ol>
      <form
        method="post"
        className="mt-(--e-5) grid gap-(--e-2)"
        onSubmit={(evento) => {
          void enviar(evento);
        }}
      >
        <label htmlFor={campoId} className="text-texto-2">
          Mensagem
        </label>
        {/* maxlength mede UTF-16; a validação abaixo respeita os 1000 code points do contrato. */}
        <textarea
          ref={campo}
          id={campoId}
          name="texto"
          rows={3}
          value={texto}
          readOnly={conversa.enviando}
          className={ENTRADA_DE_TEXTO}
          aria-describedby={`${contadorId} ${erroId}`}
          aria-invalid={erroDeTexto !== "" || undefined}
          onChange={(evento) => {
            definirTexto(evento.target.value);
            definirErroDeTexto("");
            conversa.descartarIntencao();
          }}
        />
        <div className="flex items-center justify-between gap-(--e-3)">
          <span id={contadorId} className={DICA}>
            {Array.from(texto).length} / 1000
          </span>
          <button
            type="submit"
            className={BOTAO_PRIMARIO}
            aria-disabled={conversa.enviando || conversa.carregando || undefined}
          >
            {conversa.enviando ? "Enviando…" : "Enviar"}
          </button>
        </div>
        <p id={erroId} role="alert" className={ERRO_DE_CAMPO}>
          {erroDeTexto || conversa.erro || erroDeSaida}
        </p>
        {conversa.erro !== null && (
          <button
            type="button"
            className={`${BOTAO_SECUNDARIO_SEM_MARGEM} justify-self-start`}
            onClick={conversa.tentarDeNovo}
          >
            Tentar de novo
          </button>
        )}
      </form>
      <p className="mt-(--e-7) mb-0">
        <Link to="/conexoes" className={LINK_DE_SAIDA}>
          Voltar às conexões
        </Link>
      </p>
      <DialogoDeConfirmacao
        aberto={confirmando}
        titulo="Desfazer conexão?"
        texto="A conversa e o perfil deixam de ficar disponíveis para vocês."
        acao={saindo ? "Desfazendo…" : "Desfazer"}
        enviando={saindo}
        aoConfirmar={() => {
          void desfazer();
        }}
        aoCancelar={() => {
          if (!saindoRef.current) definirConfirmando(false);
        }}
      />
      <AvisoDeSaida
        link={link}
        aoFechar={() => {
          definirLink(null);
        }}
        aoDenunciarLink={
          link !== null && !link.minha
            ? () => {
                const mensagemId = link.mensagemId;
                definirLink(null);
                definirDenuncia({ id: mensagemId, motivoInicial: "SPAM_OU_GOLPE" });
              }
            : undefined
        }
      />
      <DenunciarDialogo
        aberto={denuncia !== null}
        contexto={{ tipo: "MENSAGEM_CONEXAO", id: denuncia?.id ?? "" }}
        motivoInicial={denuncia?.motivoInicial}
        aoFechar={() => {
          definirDenuncia(null);
        }}
        aoConcluir={() => {
          definirDenunciada(true);
        }}
      />
    </>
  );
}
