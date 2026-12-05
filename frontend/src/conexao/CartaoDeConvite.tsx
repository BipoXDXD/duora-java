import { useEffect, useRef, useState, type ReactElement } from "react";
import type { MensagemDaConexao } from "../api/conexoes";
import { ErroHttp } from "../api/http";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../componentes/estilos";
import type { Canal } from "../eventos/canal";
import { useConviteDaConexao } from "./useConversa";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export function CartaoDeConvite({
  id,
  mensagem,
  eventos,
  aceitar,
  ocupado,
  navegarParaPagina,
}: {
  id: string;
  mensagem: MensagemDaConexao;
  eventos: Canal;
  aceitar: (encontroId: string) => Promise<boolean>;
  ocupado: boolean;
  navegarParaPagina: (url: string) => void;
}): ReactElement {
  if (mensagem.encontroId === null || !UUID.test(mensagem.encontroId)) return <Indisponivel />;
  if (mensagem.minha) return <p className={DICA}>Convite enviado.</p>;
  return (
    <ConviteRecebido
      id={id}
      encontroId={mensagem.encontroId}
      eventos={eventos}
      aceitar={aceitar}
      ocupado={ocupado}
      navegarParaPagina={navegarParaPagina}
    />
  );
}

function Indisponivel(): ReactElement {
  return <p className={DICA}>Convite indisponível.</p>;
}

function ConviteRecebido({
  id,
  encontroId,
  eventos,
  aceitar,
  ocupado,
  navegarParaPagina,
}: {
  id: string;
  encontroId: string;
  eventos: Canal;
  aceitar: (encontroId: string) => Promise<boolean>;
  ocupado: boolean;
  navegarParaPagina: (url: string) => void;
}): ReactElement {
  const consulta = useConviteDaConexao(id, encontroId, eventos);
  const [expirado, definirExpirado] = useState(false);
  const [erro, definirErro] = useState<string | null>(null);
  const ativa = useRef(true);
  const entrando = useRef(false);
  useEffect(() => {
    ativa.current = true;
    return () => {
      ativa.current = false;
    };
  }, []);
  async function entrar() {
    if (ocupado || entrando.current || consulta.data?.disponivel !== true || expirado) return;
    entrando.current = true;
    definirErro(null);
    try {
      if ((await aceitar(encontroId)) && ativa.current) navegarParaPagina("/encontro");
    } catch (falha) {
      if (!ativa.current) return;
      if (falha instanceof ErroHttp && falha.status === 404) definirExpirado(true);
      else definirErro("Não foi possível entrar no encontro. Tente de novo.");
    } finally {
      entrando.current = false;
    }
  }
  if (expirado || consulta.data === null || consulta.data?.disponivel === false) return <Indisponivel />;
  if (consulta.isPending) return <p className={DICA}>Carregando convite…</p>;
  if (consulta.isError)
    return (
      <div>
        <p role="alert" className={DICA}>
          Não foi possível carregar o convite.
        </p>
        <button
          type="button"
          className={BOTAO_SECUNDARIO_SEM_MARGEM}
          onClick={() => {
            void consulta.refetch();
          }}
        >
          Tentar carregar convite
        </button>
      </div>
    );
  return (
    <div className="grid gap-(--e-3) justify-items-start">
      <p className={DICA}>Convite para um encontro no {consulta.data.cenario}.</p>
      <button
        type="button"
        className={BOTAO_PRIMARIO}
        aria-disabled={ocupado || undefined}
        onClick={() => {
          void entrar();
        }}
      >
        Entrar
      </button>
      {erro !== null && (
        <p role="alert" className={DICA}>
          {erro}
        </p>
      )}
    </div>
  );
}
