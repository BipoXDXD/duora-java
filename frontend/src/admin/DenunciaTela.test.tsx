import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DenunciaTela } from "./DenunciaTela";
import { ProvedorDeNavegacaoAdmin } from "./navegacao";
import { limparStubsAdmin, stubarFetchAdmin } from "./testeApiFalsa";

afterEach(() => {
  limparStubsAdmin();
});

function detalheBase(sobrescrever: Record<string, unknown> = {}) {
  return {
    id: "den-1",
    motivo: "ASSEDIO",
    severidade: "P1",
    origem: "PESSOA",
    detalhe: "Enviou mensagem ofensiva.",
    denunciadoApelido: "Marcos",
    denunciadoFotoBorrada: "/api/fotos/1/borrada",
    denuncianteApelido: "Clara",
    situacaoDoDenunciado: "ATIVA",
    outrasPendentesContraODenunciado: 2,
    criadaEm: "2026-12-06T00:00:00Z",
    prazo: "2026-12-06T12:00:00Z",
    vencida: false,
    clipeDuracaoMs: null,
    conteudo: {
      disponivel: true,
      contexto: "ENCONTRO",
      cenario: "Jardim",
      itens: [
        {
          id: "item-1",
          tipo: "MENSAGEM",
          segmentos: [{ tipo: "TEXTO", texto: "Oi", dominio: null }],
          imagemId: null,
          criadoEm: "2026-12-06T00:00:00Z",
        },
      ],
    },
    ...sobrescrever,
  };
}

describe("DenunciaTela", () => {
  it("confirmarPedeConfirmacaoComTextoExatoEEnviaCabecalho", async () => {
    const fetchFalso = stubarFetchAdmin({
      "/api/admin/denuncias/den-1": { corpo: detalheBase() },
      "/api/admin/denuncias/den-1/confirmar": {
        corpo: { situacao: "CONFIRMADA", contaBanida: true, contaReativada: false },
      },
    });

    render(<DenunciaTela id="den-1" />);

    expect(await screen.findByText("Outras denúncias pendentes contra esta conta: 2")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Confirmar e banir" }));

    expect(
      screen.getByText(
        "Confirmar a denúncia bane Marcos na hora: as sessões caem, as conexões são desfeitas e o e-mail não pode criar outra conta.",
      ),
    ).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText("Nota interna (nunca enviada ao usuário)"), "Ofensa clara");
    const botoesConfirmar = screen.getAllByRole("button", { name: "Confirmar e banir" });
    await userEvent.click(botoesConfirmar[botoesConfirmar.length - 1] as HTMLElement);

    expect(await screen.findByRole("status")).toHaveTextContent("Marcos teve a conta banida");
    const chamadaPost = fetchFalso.mock.calls.find(([url]) => url === "/api/admin/denuncias/den-1/confirmar");
    expect(chamadaPost?.[1]).toMatchObject({
      method: "POST",
      headers: expect.objectContaining({ "X-Duora": "1", "X-Duora-Origem": "1" }) as Record<string, string>,
    });
  });

  it("conflitoMostraMensagemERecarrega", async () => {
    let leituras = 0;
    stubarFetchAdmin({
      "/api/admin/denuncias/den-1": () => {
        leituras += 1;
        return new Response(JSON.stringify(detalheBase()), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      },
      "/api/admin/denuncias/den-1/descartar": {
        status: 409,
        corpo: { codigo: "DENUNCIA_JA_RESOLVIDA", mensagem: "Já resolvida." },
      },
    });

    render(<DenunciaTela id="den-1" />);

    await screen.findByText("Marcos");
    await userEvent.click(screen.getByRole("button", { name: "Descartar" }));
    expect(screen.getByText("Descartar a denúncia?")).toBeInTheDocument();

    const botoesDescartar = screen.getAllByRole("button", { name: "Descartar" });
    await userEvent.click(botoesDescartar[botoesDescartar.length - 1] as HTMLElement);

    expect(await screen.findByText("Outra pessoa já decidiu esta denúncia.")).toBeInTheDocument();
    expect(leituras).toBeGreaterThanOrEqual(2);
  });

  it("pareceMenorTriagemClipeESuspeitaDeAbusoPedeConfirmacao", async () => {
    const navegar = vi.fn();
    stubarFetchAdmin({
      "/api/admin/denuncias/den-2": {
        corpo: detalheBase({
          id: "den-2",
          motivo: "PARECE_MENOR",
          severidade: "P0",
          origem: "TRIAGEM",
          clipeDuracaoMs: 2000,
          conteudo: {
            disponivel: true,
            contexto: "CONEXAO",
            cenario: null,
            itens: [
              {
                id: "item-img",
                tipo: "IMAGEM",
                segmentos: [],
                imagemId: "img-99",
                criadoEm: "2026-12-06T00:00:00Z",
              },
            ],
          },
        }),
      },
      "/api/admin/casos": { status: 201, corpo: { id: "caso-77" } },
    });

    render(
      <ProvedorDeNavegacaoAdmin
        valor={{
          caminhoAtual: "/admin/denuncias/den-2",
          Link: ({ to, children, ...resto }) => (
            <a href={to} {...resto}>
              {children}
            </a>
          ),
          Outlet: () => null,
          navegar,
          parametroId: () => "den-2",
        }}
      >
        <DenunciaTela />
      </ProvedorDeNavegacaoAdmin>,
    );

    expect(await screen.findByText("Denúncia automática da triagem")).toBeInTheDocument();
    expect(screen.getByText("Duração do áudio: 2 s")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Descartar" }));
    expect(
      screen.getByText("Descartar a denúncia? A conta volta a funcionar se não houver outra denúncia desse tipo."),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Cancelar" }));

    await userEvent.click(screen.getByRole("button", { name: "Suspeita de abuso infantil" }));
    expect(
      screen.getByText(
        "Isso esconde a imagem de todos, preserva uma cópia restrita, suspende a conta e abre um caso P0 para reporte à Polícia Federal.",
      ),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Abrir caso P0" }));

    await vi.waitFor(() => {
      expect(navegar).toHaveBeenCalledWith("/admin/casos/caso-77");
    });
  });
});
