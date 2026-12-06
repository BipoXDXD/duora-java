import { createContext, useContext, type ComponentType, type ReactElement, type ReactNode } from "react";

export interface PropsLinkAdmin {
  to: string;
  className?: string;
  "aria-current"?: "page";
  onClick?: () => void;
  children: ReactNode;
}

export interface NavegacaoAdmin {
  caminhoAtual: string;
  Link: ComponentType<PropsLinkAdmin>;
  Outlet: ComponentType;
  navegar: (para: string, opcoes?: { replace?: boolean }) => void;
  parametroId: () => string;
}

function LinkPadrao({ to, className, onClick, children, ...resto }: PropsLinkAdmin): ReactElement {
  return (
    <a href={to} className={className} onClick={onClick} {...resto}>
      {children}
    </a>
  );
}

function OutletPadrao(): ReactElement | null {
  return null;
}

const navegacaoPadrao: NavegacaoAdmin = {
  caminhoAtual: typeof window !== "undefined" ? window.location.pathname : "/admin",
  Link: LinkPadrao,
  Outlet: OutletPadrao,
  navegar: (para: string) => {
    if (typeof window !== "undefined") {
      window.location.assign(para);
    }
  },
  parametroId: () => "",
};

const ContextoNavegacaoAdmin = createContext<NavegacaoAdmin>(navegacaoPadrao);

export function ProvedorDeNavegacaoAdmin({
  valor,
  children,
}: {
  valor: NavegacaoAdmin;
  children: ReactNode;
}): ReactElement {
  return <ContextoNavegacaoAdmin.Provider value={valor}>{children}</ContextoNavegacaoAdmin.Provider>;
}

export function AdminLink(props: PropsLinkAdmin): ReactElement {
  const { Link } = useContext(ContextoNavegacaoAdmin);
  return <Link {...props} />;
}

export function AdminOutlet(): ReactElement | null {
  const { Outlet } = useContext(ContextoNavegacaoAdmin);
  return <Outlet />;
}

export function useAdminCaminho(): string {
  return useContext(ContextoNavegacaoAdmin).caminhoAtual;
}

export function useAdminNavegar(): NavegacaoAdmin["navegar"] {
  return useContext(ContextoNavegacaoAdmin).navegar;
}

export function useAdminParametroId(): string {
  return useContext(ContextoNavegacaoAdmin).parametroId();
}
