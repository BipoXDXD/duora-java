import { useEffect, useState, type ReactElement, type ReactNode } from "react";
import { ErroHttp } from "../api/http";
import { BOTAO_SECUNDARIO_SEM_MARGEM, LINK_DE_ACAO, TITULO_DA_CASCA } from "../componentes/estilos";
import { verificarEuAdmin } from "./api";
import { AdminLink, AdminOutlet, useAdminCaminho, useAdminNavegar } from "./navegacao";
import { useConsultaAdmin } from "./useConsultaAdmin";

interface ItemDeNavegacao {
  to: string;
  rotulo: string;
  exato?: boolean;
}

interface GrupoDeNavegacao {
  titulo: string;
  itens: ItemDeNavegacao[];
}

const GRUPOS_DA_BARRA: GrupoDeNavegacao[] = [
  {
    titulo: "Visão geral",
    itens: [{ to: "/admin", rotulo: "Resumo", exato: true }],
  },
  {
    titulo: "Filas",
    itens: [
      { to: "/admin/denuncias", rotulo: "Denúncias" },
      { to: "/admin/fotos", rotulo: "Fotos" },
      { to: "/admin/denuncias-publicas", rotulo: "Denúncias públicas" },
      { to: "/admin/recursos", rotulo: "Recursos" },
      { to: "/admin/casos", rotulo: "Casos" },
    ],
  },
  {
    titulo: "Registros",
    itens: [{ to: "/admin/auditoria", rotulo: "Auditoria" }],
  },
  {
    titulo: "Piloto",
    itens: [
      { to: "/admin/piloto", rotulo: "Piloto" },
      { to: "/admin/metricas", rotulo: "Métricas" },
    ],
  },
];

type EstadoDeAcesso =
  | { tipo: "verificando" }
  | { tipo: "autorizado" }
  | { tipo: "negado" }
  | { tipo: "reautenticar"; mensagem: string }
  | { tipo: "erro"; mensagem: string };

function itemAtivo(caminhoAtual: string, item: ItemDeNavegacao): boolean {
  if (item.exato === true) {
    return caminhoAtual === item.to;
  }
  return caminhoAtual === item.to || caminhoAtual.startsWith(`${item.to}/`);
}

function resolverEstadoDeAcesso(carregando: boolean, dados: { admin: boolean } | null, erro: unknown): EstadoDeAcesso {
  if (carregando && dados === null && erro === null) {
    return { tipo: "verificando" };
  }
  if (erro !== null) {
    if (erro instanceof ErroHttp) {
      if (erro.codigo === "REAUTENTICACAO_NECESSARIA" || erro.status === 401) {
        return {
          tipo: "reautenticar",
          mensagem: erro.mensagem ?? "Sua sessão administrativa expirou. Entre novamente para continuar.",
        };
      }
      if (erro.status === 403) {
        return { tipo: "negado" };
      }
    }
    return { tipo: "erro", mensagem: "Não foi possível verificar seu acesso administrativo." };
  }
  if (dados?.admin === true) {
    return { tipo: "autorizado" };
  }
  return { tipo: "negado" };
}

function NavegacaoAgrupada({
  caminhoAtual,
  aoNavegar,
}: {
  caminhoAtual: string;
  aoNavegar?: () => void;
}): ReactElement {
  return (
    <nav aria-label="Navegação administrativa" className="grid gap-(--e-5)">
      {GRUPOS_DA_BARRA.map((grupo) => (
        <div key={grupo.titulo} className="grid gap-(--e-2)">
          <p className="m-0 px-(--e-3) text-[0.75rem] font-semibold uppercase tracking-wider text-texto-3">
            {grupo.titulo}
          </p>
          <ul role="list" className="m-0 p-0 list-none grid gap-(--e-1)">
            {grupo.itens.map((item) => {
              const ativo = itemAtivo(caminhoAtual, item);
              return (
                <li key={item.to}>
                  <AdminLink
                    to={item.to}
                    aria-current={ativo ? "page" : undefined}
                    onClick={aoNavegar}
                    className={[
                      "flex items-center min-h-[44px] px-(--e-3) rounded-(--raio) text-[0.9375rem] font-semibold no-underline",
                      "[transition:background_var(--transicao),color_var(--transicao)]",
                      ativo
                        ? "bg-noite-700 text-ambar border border-ceu-600"
                        : "text-texto-2 hover:bg-noite-800 hover:text-marfim",
                    ].join(" ")}
                  >
                    {item.rotulo}
                  </AdminLink>
                </li>
              );
            })}
          </ul>
        </div>
      ))}
    </nav>
  );
}

/**
 * Moldura administrativa protegida: só renderiza a barra lateral e o conteúdo após confirmação
 * positiva de `GET /api/admin/eu`. Sem sessão ou com sessão expirada redireciona para `/entrar`;
 * sem papel administrativo exibe recusa fechada com retorno ao terraço.
 */
export function LayoutAdmin({ children }: { children?: ReactNode } = {}): ReactElement {
  const caminhoAtual = useAdminCaminho();
  const navegar = useAdminNavegar();
  const [menuAberto, definirMenuAberto] = useState(false);
  const { dados, carregando, erro, recarregar } = useConsultaAdmin(verificarEuAdmin);
  const estado = resolverEstadoDeAcesso(carregando, dados, erro);

  // O painel só existe em português, mesmo quando o resto do site está em inglês.
  useEffect(() => {
    const anterior = document.documentElement.lang;
    document.documentElement.lang = "pt-BR";
    return () => {
      document.documentElement.lang = anterior;
    };
  }, []);

  useEffect(() => {
    if (estado.tipo === "reautenticar") {
      navegar("/entrar", { replace: true });
    }
  }, [estado.tipo, navegar]);

  if (estado.tipo !== "autorizado") {
    return (
      <div className="min-h-dvh bg-noite-900 text-marfim px-(--e-5) py-(--e-8)">
        <main className="mx-auto max-w-[44ch] grid gap-(--e-4)">
          <title>Moderação | Duora</title>
          {estado.tipo === "verificando" && (
            <>
              <h1 className={TITULO_DA_CASCA}>Moderação</h1>
              <p role="status" className="m-0 text-texto-2 text-[1.0625rem]">
                Verificando acesso administrativo…
              </p>
            </>
          )}
          {estado.tipo === "negado" && (
            <>
              <h1 className={TITULO_DA_CASCA}>Acesso restrito</h1>
              <p role="alert" className="m-0 text-texto-2 text-[1.0625rem]">
                Você não tem acesso a esta área.
              </p>
              <AdminLink to="/" className={LINK_DE_ACAO}>
                Voltar ao terraço
              </AdminLink>
            </>
          )}
          {estado.tipo === "reautenticar" && (
            <>
              <h1 className={TITULO_DA_CASCA}>Reautenticação necessária</h1>
              <p role="alert" className="m-0 text-texto-2 text-[1.0625rem]">
                {estado.mensagem}
              </p>
              <AdminLink to="/entrar" className={LINK_DE_ACAO}>
                Entrar novamente
              </AdminLink>
            </>
          )}
          {estado.tipo === "erro" && (
            <>
              <h1 className={TITULO_DA_CASCA}>Erro de acesso</h1>
              <p role="alert" className="m-0 text-coral text-[1.0625rem]">
                {estado.mensagem}
              </p>
              <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={recarregar}>
                Tentar de novo
              </button>
            </>
          )}
        </main>
      </div>
    );
  }

  return (
    <div className="min-h-dvh bg-noite-900 text-marfim flex flex-col md:flex-row overflow-x-hidden">
      <a
        href="#conteudo-admin"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:px-4 focus:py-2 focus:rounded-(--raio) focus:bg-ambar focus:text-ambar-tinta focus:font-semibold"
      >
        Ir para o conteúdo principal
      </a>

      <header className="md:hidden border-b border-ceu-600 bg-noite-950 px-(--e-4) py-(--e-3)">
        <div className="flex items-center justify-between gap-(--e-3)">
          <span className="font-titulo font-semibold text-[1.125rem] text-marfim">Duora · Moderação</span>
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-expanded={menuAberto}
            aria-controls="menu-admin-mobile"
            onClick={() => {
              definirMenuAberto((aberto) => !aberto);
            }}
          >
            {menuAberto ? "Fechar menu" : "Menu"}
          </button>
        </div>
        {menuAberto && (
          <div id="menu-admin-mobile" className="pt-(--e-4) pb-(--e-2) grid gap-(--e-4)">
            <NavegacaoAgrupada
              caminhoAtual={caminhoAtual}
              aoNavegar={() => {
                definirMenuAberto(false);
              }}
            />
            <div className="pt-(--e-3) border-t border-ceu-600">
              <AdminLink
                to="/"
                className="inline-flex items-center min-h-[44px] text-texto-2 underline underline-offset-4 hover:text-marfim"
                onClick={() => {
                  definirMenuAberto(false);
                }}
              >
                Voltar ao terraço
              </AdminLink>
            </div>
          </div>
        )}
      </header>

      <aside
        aria-label="Menu da moderação"
        className="hidden md:flex md:flex-col md:w-64 md:shrink-0 border-r border-ceu-600 bg-noite-950 p-(--e-5) justify-between gap-(--e-6)"
      >
        <div className="grid gap-(--e-6)">
          <div>
            <p className="m-0 font-titulo font-semibold text-[1.25rem] text-marfim">Duora · Moderação</p>
            <p className="mt-(--e-1) mb-0 text-[0.8125rem] text-texto-3">Painel administrativo</p>
          </div>
          <NavegacaoAgrupada caminhoAtual={caminhoAtual} />
        </div>
        <div className="pt-(--e-4) border-t border-ceu-600">
          <AdminLink
            to="/"
            className="inline-flex items-center min-h-[44px] text-[0.9375rem] text-texto-2 underline underline-offset-4 hover:text-marfim"
          >
            Voltar ao terraço
          </AdminLink>
        </div>
      </aside>

      <main
        id="conteudo-admin"
        className="flex-1 min-w-0 w-full max-w-6xl px-(--e-4) py-(--e-5) md:px-(--e-6) md:py-(--e-6)"
      >
        {children ?? <AdminOutlet />}
      </main>
    </div>
  );
}
