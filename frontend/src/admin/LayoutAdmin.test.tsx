import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { LayoutAdmin } from "./LayoutAdmin";
import { ProvedorDeNavegacaoAdmin } from "./navegacao";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

describe("LayoutAdmin", () => {
  it("naoAdminVeTextoDeAcessoELinkParaInicioSemConteudoAdmin", async () => {
    stubarFetchAdmin({
      "/api/admin/eu": {
        status: 403,
        corpo: { codigo: "ACESSO_NEGADO", mensagem: "Você não tem permissão para acessar esta área." },
      },
    });

    render(
      <LayoutAdmin>
        <p>Conteúdo secreto</p>
      </LayoutAdmin>,
    );

    expect(await screen.findByText("Você não tem acesso a esta área.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Voltar ao terraço" })).toHaveAttribute("href", "/");
    expect(screen.queryByText("Conteúdo secreto")).not.toBeInTheDocument();
    expect(screen.queryByRole("navigation", { name: "Navegação administrativa" })).not.toBeInTheDocument();
  });

  it("reautenticacaoNecessariaNavegaParaEntrar", async () => {
    const navegar = vi.fn();
    stubarFetchAdmin({
      "/api/admin/eu": {
        status: 403,
        corpo: {
          codigo: "REAUTENTICACAO_NECESSARIA",
          mensagem: "Sua sessão administrativa expirou. Entre novamente para continuar.",
        },
      },
    });

    render(
      <ProvedorDeNavegacaoAdmin
        valor={{
          caminhoAtual: "/admin",
          Link: ({ to, children, ...resto }) => (
            <a href={to} {...resto}>
              {children}
            </a>
          ),
          Outlet: () => null,
          navegar,
          parametroId: () => "",
        }}
      >
        <LayoutAdmin>
          <p>Conteúdo secreto</p>
        </LayoutAdmin>
      </ProvedorDeNavegacaoAdmin>,
    );

    await vi.waitFor(() => {
      expect(navegar).toHaveBeenCalledWith("/entrar", { replace: true });
    });
    expect(screen.queryByText("Conteúdo secreto")).not.toBeInTheDocument();
  });

  it("adminAutorizadoVeNavegacaoAgrupadaEConteudo", async () => {
    stubarFetchAdmin({
      "/api/admin/eu": { corpo: { admin: true } },
    });

    render(
      <LayoutAdmin>
        <h1>Painel carregado</h1>
      </LayoutAdmin>,
    );

    expect(await screen.findByRole("heading", { level: 1, name: "Painel carregado" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Resumo" })).toHaveAttribute("href", "/admin");
    expect(screen.getByRole("link", { name: "Denúncias" })).toHaveAttribute("href", "/admin/denuncias");
    expect(screen.getByRole("link", { name: "Fotos" })).toHaveAttribute("href", "/admin/fotos");
    expect(screen.getByRole("link", { name: "Denúncias públicas" })).toHaveAttribute(
      "href",
      "/admin/denuncias-publicas",
    );
    expect(screen.getByRole("link", { name: "Recursos" })).toHaveAttribute("href", "/admin/recursos");
    expect(screen.getByRole("link", { name: "Casos" })).toHaveAttribute("href", "/admin/casos");
    expect(screen.getByRole("link", { name: "Auditoria" })).toHaveAttribute("href", "/admin/auditoria");
    expect(screen.getByRole("link", { name: "Piloto" })).toHaveAttribute("href", "/admin/piloto");
    expect(screen.getByRole("link", { name: "Métricas" })).toHaveAttribute("href", "/admin/metricas");
  });

  // O painel só existe em português, mesmo quando o resto do site está em inglês.
  it("declaraPortuguesEnquantoOPainelEstaAberto", async () => {
    document.documentElement.lang = "en-US";
    stubarFetchAdmin({ "/api/admin/eu": { status: 200, corpo: { admin: true } } });

    const { unmount } = render(
      <LayoutAdmin>
        <p>Conteúdo</p>
      </LayoutAdmin>,
    );
    expect(await screen.findByText("Conteúdo")).toBeInTheDocument();
    expect(document.documentElement.lang).toBe("pt-BR");

    unmount();
    expect(document.documentElement.lang).toBe("en-US");
  });
});
