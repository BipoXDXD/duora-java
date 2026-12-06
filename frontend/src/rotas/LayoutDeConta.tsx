import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useCallback, useEffect, useRef } from "react";
import { Link, Outlet, useLocation, useMatches, useNavigate } from "react-router";
import { lerDetalhesContaIndisponivel } from "../api/http";
import { Rodape } from "../componentes/Rodape";
import { guardarContaIndisponivel } from "../conta/estadoIndisponivel";
import { canal, type Canal } from "../eventos/canal";
import { useEvento } from "../eventos/useEvento";
import { CASCA } from "../telas/conta/textos";
import { renovarAvisos } from "../notificacao/avisos";
import { ChamadaRecebida } from "../voz/ChamadaRecebida";
import { consultaDaConta, consultaDasVersoesLegais, esquecerASessao } from "./consultas";

/** handle da rota de um texto longo (os documentos legais): a coluna abre para a largura de leitura. */
export const LARGURA_DE_LEITURA = { largura: "leitura" } as const;

function pedeLeitura(handle: unknown): boolean {
  return typeof handle === "object" && handle !== null && "largura" in handle && handle.largura === "leitura";
}

/** Na casca, o rodapé navega pelo roteador: sair do cadastro para os Termos não recarrega a página. */
function LinkDaCasca({ href, className, children }: { href: string; className: string; children: ReactNode }) {
  return (
    <Link to={href} className={className}>
      {children}
    </Link>
  );
}

/**
 * Moldura das telas de conta: a mesma noite e as mesmas fontes do terraço, mas sem a cena nem o
 * topo do encontro. Coluna única de leitura, alinhada à esquerda, com respiro maior no alto. O rodapé
 * fica fora do main, no fim da coluna, e lê o contato do mesmo cache das versões que o cadastro usa.
 * Serve ao layout, à espera da primeira carga e à falha de qualquer rota da casca.
 */
export function MolduraDeConta({ children }: { children: ReactNode }) {
  const leitura = useMatches().some((rota) => pedeLeitura(rota.handle));
  const clienteDeConsulta = useQueryClient();
  const obterContato = useCallback(
    async () => (await clienteDeConsulta.query(consultaDasVersoesLegais)).contato,
    [clienteDeConsulta],
  );
  return (
    <div className="min-h-dvh flex flex-col bg-noite-900 text-marfim px-(--e-5)">
      <div className={`mx-auto w-full flex-1 flex flex-col ${leitura ? "max-w-[68ch]" : "max-w-[40ch]"}`}>
        <main className="flex-1 pt-(--e-8) pb-(--e-7) celular:pt-(--e-7)">{children}</main>
        <div className="pb-(--e-5)">
          <Rodape obterContato={obterContato} link={LinkDaCasca} />
        </div>
      </div>
    </div>
  );
}

/**
 * Na primeira vez que a conta da sessão aparece ATIVA nesta carga (pelo guarda de uma rota ou pelo
 * login), renova a inscrição dos avisos no servidor, em silêncio. Só observa o cache: não pede a conta.
 */
function useRenovacaoDosAvisos() {
  const { data: conta } = useQuery({ ...consultaDaConta, enabled: false });
  const renovada = useRef(false);
  useEffect(() => {
    if (renovada.current || conta?.estado !== "ATIVA") {
      return;
    }
    renovada.current = true;
    void renovarAvisos(conta);
  }, [conta]);
}

function ObservadorDeChamadaRecebida({ canalEventos }: { canalEventos: Canal }) {
  const { data: conta } = useQuery({ ...consultaDaConta, enabled: false });
  const localizacao = useLocation();
  return (
    <ChamadaRecebida
      ativa={conta?.estado === "ATIVA"}
      caminhoAtual={localizacao.pathname}
      canalEventos={canalEventos}
    />
  );
}

function OuvinteModeracaoConta({
  canalEventos,
  aoReceber,
}: {
  canalEventos: Canal;
  aoReceber: (dados: unknown) => void;
}): null {
  useEvento<unknown>("moderacao.conta", aoReceber, canalEventos);
  return null;
}

function ObservadorDeModeracaoDaConta({ canalEventos }: { canalEventos: Canal }) {
  const { data: conta } = useQuery({ ...consultaDaConta, enabled: false });
  const clienteDeConsulta = useQueryClient();
  const navegar = useNavigate();
  const podeAssinar = conta?.estado === "ATIVA" && (canalEventos !== canal || typeof EventSource !== "undefined");

  if (!podeAssinar) {
    return null;
  }

  return (
    <OuvinteModeracaoConta
      canalEventos={canalEventos}
      aoReceber={(dados) => {
        const detalhes = lerDetalhesContaIndisponivel(dados);
        canalEventos.encerrar?.();
        guardarContaIndisponivel(detalhes);
        esquecerASessao(clienteDeConsulta);
        void navegar("/conta/indisponivel", { replace: true, state: detalhes });
      }}
    />
  );
}

/** O layout da rota "/": cada tela da casca entra no main da moldura. */
export function LayoutDeConta({ canalEventos = canal }: { canalEventos?: Canal } = {}) {
  useRenovacaoDosAvisos();
  return (
    <MolduraDeConta>
      <ObservadorDeModeracaoDaConta canalEventos={canalEventos} />
      <ObservadorDeChamadaRecebida canalEventos={canalEventos} />
      <Outlet />
    </MolduraDeConta>
  );
}

/** A primeira carga da casca, até o guarda e o chunk da tela chegarem: a moldura com o aviso de espera. */
export function CarregandoDaCasca() {
  return (
    <MolduraDeConta>
      <p role="status" className="m-0 text-texto-2 text-[1.125rem] leading-[1.5]">
        {CASCA.carregando}
      </p>
    </MolduraDeConta>
  );
}
