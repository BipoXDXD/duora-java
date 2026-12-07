import { type ComponentType, useMemo } from "react";
import type { QueryClient } from "@tanstack/react-query";
import {
  Link,
  type LoaderFunctionArgs,
  matchRoutes,
  Outlet,
  redirectDocument,
  type RouteObject,
  type ShouldRevalidateFunctionArgs,
  useLocation,
  useNavigate,
  useParams,
} from "react-router";
import type { CenarioDoConvite } from "../api/encontros";
import type { Conta } from "../api/estadoDaConta";
import type { EstadoNaFila, Movimento } from "../api/fila";
import type { MeuPerfil, SituacaoDaLocalizacao } from "../api/perfil";
import type { DadosDoRecurso } from "./RotasDeContaIndisponivel";
import type { DadosDaConfirmacao } from "../telas/conta/ConfirmarEntrada";
import type { DadosDaVerificacao } from "../telas/verificacao/VerificacaoPagina";
import { CAMINHO_DA_VERIFICACAO } from "./caminhosDaCasca";
import {
  consultaDaLocalizacao,
  consultaDaOrientacao,
  consultaDasPreferencias,
  consultaDasVersoesLegais,
  consultaDaVerificacao,
  consultaDaDecisao,
  consultaDaFila,
  consultaDaConta,
  consultaDosCenariosDoConvite,
  consultaDoMeuPerfil,
  consultaDoMovimento,
  consultaDoNamoro,
  consultaDoPerfilPublico,
} from "./consultas";
import { guardarConvitePendente, lerConvitePendente, tomarConvitePendente } from "./convitePendente";
import { ErroDaConta } from "./ErroDaConta";
import { comContaAtiva, exigirConta } from "./guardas";
import { CarregandoDaCasca, LARGURA_DE_LEITURA, LayoutDeConta } from "./LayoutDeConta";
import { NaoEncontrada } from "./NaoEncontrada";
import { marcarNavegacaoEntreDocumentos } from "./navegacaoNoDocumento";

export interface ContextoDaCasca {
  clienteDeConsulta: QueryClient;
  /**
   * Entrega o #t= do link mágico (lido antes do primeiro render) e o esquece: a segunda chamada
   * devolve null. Fora de /entrar/confirmar, sempre null.
   */
  tomarTokenDoLink: () => string | null;
  /**
   * Entrega o #convite= do link do convite privado (lido antes do primeiro render) e o esquece: a
   * segunda chamada devolve null. Fora de /convite, sempre null.
   */
  tomarConviteDoLink: () => string | null;
  /** O pathname da carga, antes de qualquer SPA: decide a política de segurança do documento. */
  caminhoDaCarga: string;
}

export { CAMINHO_DA_VERIFICACAO };

/** O que o loader de /encontrar entrega; `movimento` é null quando a leitura falha (só enfeita a tela). */
export interface DadosDoEncontrar {
  perfil: MeuPerfil;
  fila: EstadoNaFila | null;
  movimento: Movimento | null;
  localizacao: SituacaoDaLocalizacao;
}

/** O que o loader de /encontrar/fila entrega; `movimento` é null quando a leitura falha, como no /encontrar. */
export interface DadosDaFila {
  fila: EstadoNaFila | null;
  movimento: Movimento | null;
  localizacao: SituacaoDaLocalizacao;
}

/** O que o loader de /convite entrega: sem redirecionar, a tela decide pelo estado da conta. */
export interface DadosDoConvite {
  conta: Conta | null;
  convite: string | null;
}

/** Loader que troca a navegação pelo roteador por uma carga nova do documento, no mesmo endereço. */
function recarregarODocumento({ url }: LoaderFunctionArgs): never {
  marcarNavegacaoEntreDocumentos(url.pathname);
  throw redirectDocument(url.pathname + url.search + url.hash);
}

const CONVERSA_COM_VOZ = /^\/conexoes\/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

function politicaDoDocumento(caminho: string): "normal" | "voz" | "verificacao" {
  if (caminho === CAMINHO_DA_VERIFICACAO) return "verificacao";
  if (caminho === "/encontro" || CONVERSA_COM_VOZ.test(caminho)) return "voz";
  return "normal";
}

/**
 * A verificação e a voz têm políticas próprias, recebidas na carga do documento. Atravessar uma
 * dessas fronteiras recarrega a página, inclusive ao sair; a URL trocada por SPA não muda a policy.
 * Fora da rota já carregada, a recarga dispensa o lazy do destino para não depender do download de
 * um chunk que este documento não vai mostrar. Na conversa já aberta, o loader confere o caminho
 * concreto: outro UUID válido usa SPA, mas caminho inválido sai do documento de voz. A carga direta
 * de um ID inválido continua normal e não entra em loop de recarga.
 */
export function isolarDocumentoDaVerificacao(filhas: RouteObject[], caminhoDaCarga: string): RouteObject[] {
  const politicaDaCarga = politicaDoDocumento(caminhoDaCarga);
  return filhas.map((filha) => {
    const conversa = filha.path === "conexoes/:id";
    const caminhoDaRota = `/${filha.path ?? ""}`;
    // O router reconhece segmentos decodificados; a policy acima continua usando o caminho bruto.
    if (conversa && matchRoutes([filha], caminhoDaCarga) !== null) {
      const original = filha.loader;
      const revalidar = filha.shouldRevalidate;
      return {
        ...filha,
        shouldRevalidate: (argumentos: ShouldRevalidateFunctionArgs) =>
          politicaDoDocumento(argumentos.nextUrl.pathname) !== politicaDaCarga ||
          (revalidar?.(argumentos) ?? argumentos.defaultShouldRevalidate),
        loader: (argumentos: LoaderFunctionArgs) => {
          if (politicaDoDocumento(argumentos.url.pathname) !== politicaDaCarga) recarregarODocumento(argumentos);
          return typeof original === "function" ? original(argumentos) : null;
        },
      };
    }
    const politicaDaRota = conversa ? "voz" : politicaDoDocumento(caminhoDaRota);
    // Só o path e o loader: com o lazy, o roteador esperaria o chunk de uma tela que este documento
    // nunca mostra antes de recarregar, e a falha desse download viraria o erro da casca.
    return politicaDaRota === politicaDaCarga ? filha : { path: filha.path, loader: recarregarODocumento };
  });
}

function CascaRaiz() {
  const { pathname } = useLocation();
  if (pathname === "/admin" || pathname.startsWith("/admin/")) {
    return <Outlet />;
  }
  return <LayoutDeConta />;
}

/**
 * A árvore da casca: o layout de conta por fora e, dentro dele, cada tela com `lazy` (cada uma no
 * seu chunk). A raiz responde pelas bordas de todas as rotas: o `HydrateFallback` mostra a moldura
 * com o aviso de espera enquanto a primeira tela (guarda e chunk) chega, e o `ErrorBoundary` cobre
 * a falha de qualquer rota (guarda, download do chunk ou render da tela), também na moldura. O contexto chega às telas que precisam do cliente de consulta ou do token do link. As
 * rotas que exigem conta têm o guarda no loader, fora do chunk da tela. O React Router roda o loader
 * e o `lazy` em paralelo: o chunk pode baixar mesmo quando o guarda redireciona, mas a tela só
 * aparece depois que o guarda a libera. As filhas passam pelo isolamento das políticas do documento.
 */
export function criarRotas({
  clienteDeConsulta,
  tomarTokenDoLink,
  tomarConviteDoLink,
  caminhoDaCarga,
}: ContextoDaCasca): RouteObject[] {
  /**
   * O convite vem do link (primeira chegada) ou do aparelho (a volta depois de entrar). Sem conta
   * ATIVA, o do link fica guardado por 1 hora para a volta, e o do aparelho só é lido: revisitar não
   * renova o prazo. Com ela, sai do aparelho e vai para a tela. A conta é lida antes de tomar o
   * convite: se a leitura falha, o "Tentar de novo" ainda o encontra.
   */
  async function carregarConvite(): Promise<DadosDoConvite> {
    const conta = await clienteDeConsulta.query(consultaDaConta);
    const agora = Date.now();
    const doLink = tomarConviteDoLink();
    if (conta?.estado === "ATIVA") {
      return { conta, convite: doLink ?? tomarConvitePendente(agora) };
    }
    if (doLink !== null) {
      guardarConvitePendente(doLink, agora);
    }
    return { conta, convite: doLink ?? lerConvitePendente(agora) };
  }

  return [
    {
      path: "/",
      Component: CascaRaiz,
      HydrateFallback: CarregandoDaCasca,
      ErrorBoundary: ErroDaConta,
      children: isolarDocumentoDaVerificacao(
        [
          {
            path: "entrar",
            lazy: async () => ({ Component: (await import("../telas/conta/Entrar")).Entrar }),
          },
          {
            path: "entrar/confirmar",
            // O loader roda a cada chegada à rota, fora do React: só a primeira recebe o token. Quem
            // volta à tela pelo histórico (token já gasto ou em uso) cai no "sem token".
            loader: (): DadosDaConfirmacao => ({ token: tomarTokenDoLink() }),
            // Sem revalidar: uma nova leitura com a tela aberta trocaria o token por null.
            shouldRevalidate: () => false,
            lazy: async () => ({
              Component: (await import("../telas/conta/ConfirmarEntrada")).ConfirmarEntradaDaRota,
            }),
          },
          {
            path: "cadastro",
            loader: () => exigirConta(clienteDeConsulta, ["PENDENTE"]),
            lazy: async () => ({ Component: (await import("../telas/conta/Cadastro")).Cadastro }),
          },
          {
            path: "verificacao",
            loader: async (): Promise<DadosDaVerificacao> => ({
              conta: await exigirConta(clienteDeConsulta, ["AGUARDANDO_VERIFICACAO"]),
              situacao: await clienteDeConsulta.query(consultaDaVerificacao),
              legal: await clienteDeConsulta.query(consultaDasVersoesLegais),
            }),
            lazy: async () => ({
              Component: (await import("../telas/verificacao/VerificacaoPagina")).VerificacaoPagina,
            }),
          },
          {
            path: "conta",
            loader: () => exigirConta(clienteDeConsulta, ["AGUARDANDO_VERIFICACAO", "ATIVA"]),
            lazy: async () => ({ Component: (await import("../telas/conta/MinhaConta")).MinhaConta }),
          },
          {
            path: "conta/indisponivel",
            lazy: async () => ({
              Component: (await import("./RotasDeContaIndisponivel")).ContaIndisponivelRota,
            }),
          },
          {
            path: "recurso",
            loader: (): DadosDoRecurso => ({ token: tomarTokenDoLink() }),
            shouldRevalidate: () => false,
            lazy: async () => ({
              Component: (await import("./RotasDeContaIndisponivel")).PedirRevisaoRota,
            }),
          },
          {
            path: "termos",
            handle: LARGURA_DE_LEITURA,
            lazy: async () => ({ Component: (await import("../telas/legal/DocumentoLegalPagina")).TermosDeUso }),
          },
          {
            path: "privacidade",
            handle: LARGURA_DE_LEITURA,
            lazy: async () => ({
              Component: (await import("../telas/legal/DocumentoLegalPagina")).PoliticaDePrivacidade,
            }),
          },
          {
            path: "seguranca",
            handle: LARGURA_DE_LEITURA,
            lazy: async () => ({
              Component: (await import("../telas/legal/DocumentoLegalPagina")).CentralDeSeguranca,
            }),
          },
          {
            path: "denunciar",
            lazy: async () => ({ Component: (await import("../telas/legal/DenunciarPublico")).DenunciarPublico }),
          },
          {
            path: "encarregado",
            lazy: async () => ({ Component: (await import("../telas/legal/Encarregado")).Encarregado }),
          },
          {
            // As telas de perfil: só a conta ATIVA. Cada loader passa pelo guarda antes de pedir os
            // dados e deixa a resposta no cache das consultas, que a tela lê.
            path: "perfil",
            loader: () => comContaAtiva(clienteDeConsulta, () => clienteDeConsulta.query(consultaDoMeuPerfil)),
            lazy: async () => ({ Component: (await import("../telas/perfil/LayoutDoPerfil")).LayoutDoPerfil }),
            children: [
              {
                index: true,
                lazy: async () => ({ Component: (await import("../telas/perfil/MeuPerfil")).MeuPerfil }),
              },
              {
                path: "preferencias",
                loader: () =>
                  comContaAtiva(clienteDeConsulta, () =>
                    Promise.all([
                      clienteDeConsulta.query(consultaDasPreferencias),
                      clienteDeConsulta.query(consultaDaLocalizacao),
                    ]),
                  ),
                lazy: async () => ({ Component: (await import("../telas/perfil/Preferencias")).Preferencias }),
              },
              {
                path: "namoro",
                // Sem Namoro nas intenções, a tela só aponta para Meu perfil: o loader nem pede os dados.
                loader: () =>
                  comContaAtiva(clienteDeConsulta, async () => {
                    const perfil = await clienteDeConsulta.query(consultaDoMeuPerfil);
                    return perfil.intencoes.includes("NAMORO") ? clienteDeConsulta.query(consultaDoNamoro) : null;
                  }),
                lazy: async () => ({ Component: (await import("../telas/perfil/Namoro")).Namoro }),
              },
              {
                path: "orientacao",
                loader: () => comContaAtiva(clienteDeConsulta, () => clienteDeConsulta.query(consultaDaOrientacao)),
                lazy: async () => ({ Component: (await import("../telas/perfil/Orientacao")).Orientacao }),
              },
            ],
          },
          {
            // Espelha PREFIXOS_DA_CASCA: o back encaminha /perfis/{contaId} ao index.html.
            path: "perfis/:contaId",
            loader: ({ params }: LoaderFunctionArgs) =>
              comContaAtiva(clienteDeConsulta, () =>
                clienteDeConsulta.query(consultaDoPerfilPublico(params.contaId ?? "")),
              ),
            lazy: async () => ({
              Component: (await import("../telas/perfil/PerfilDeOutraPessoa")).PerfilDeOutraPessoa,
            }),
          },
          {
            // As telas de encontrar: só a conta ATIVA. O movimento só enfeita a tela: a falha dele
            // não derruba a rota.
            path: "encontrar",
            loader: () =>
              comContaAtiva(clienteDeConsulta, async (): Promise<DadosDoEncontrar> => {
                const [perfil, fila, movimento, localizacao] = await Promise.all([
                  clienteDeConsulta.query(consultaDoMeuPerfil),
                  clienteDeConsulta.query(consultaDaFila),
                  // Sem novas tentativas: uma falha transitória não segura a tela.
                  clienteDeConsulta.query({ ...consultaDoMovimento, retry: false }).catch(() => null),
                  clienteDeConsulta.query(consultaDaLocalizacao),
                ]);
                return { perfil, fila, movimento, localizacao };
              }),
            lazy: async () => ({ Component: (await import("../telas/encontrar/Encontrar")).Encontrar }),
          },
          {
            path: "encontrar/fila",
            loader: () =>
              comContaAtiva(clienteDeConsulta, async (): Promise<DadosDaFila> => {
                const [fila, movimento, localizacao] = await Promise.all([
                  clienteDeConsulta.query(consultaDaFila),
                  clienteDeConsulta.query({ ...consultaDoMovimento, retry: false }).catch(() => null),
                  clienteDeConsulta.query(consultaDaLocalizacao),
                ]);
                return { fila, movimento, localizacao };
              }),
            lazy: async () => ({ Component: (await import("../telas/encontrar/Fila")).Fila }),
          },
          {
            path: "encontrar/convite",
            loader: (): Promise<CenarioDoConvite[]> =>
              comContaAtiva(clienteDeConsulta, () => clienteDeConsulta.query(consultaDosCenariosDoConvite)),
            lazy: async () => ({ Component: (await import("../telas/encontrar/CriarConvite")).CriarConvite }),
          },
          {
            path: "encontros/:encontroId/decisao",
            loader: ({ params }: LoaderFunctionArgs) =>
              comContaAtiva(clienteDeConsulta, () =>
                clienteDeConsulta.query(consultaDaDecisao(params.encontroId ?? "")),
              ),
            lazy: async () => ({ Component: (await import("../telas/encontrar/DecisaoPagina")).DecisaoPagina }),
          },
          {
            path: "conexoes",
            loader: () => comContaAtiva(clienteDeConsulta, () => Promise.resolve(null)),
            lazy: async () => ({ Component: (await import("../conexao/ConexoesTela")).ConexoesTela }),
          },
          {
            path: "conexoes/:id",
            loader: () => comContaAtiva(clienteDeConsulta, () => Promise.resolve(null)),
            lazy: async () => ({ Component: (await import("../conexao/ConversaTela")).ConversaTela }),
          },
          {
            path: "conexoes/:id/perfil",
            loader: () => comContaAtiva(clienteDeConsulta, () => Promise.resolve(null)),
            lazy: async () => ({ Component: (await import("../conexao/PerfilDaConexaoTela")).PerfilDaConexaoTela }),
          },
          {
            // Aberta também sem sessão: quem não pode usar o convite agora o leva guardado para
            // depois de entrar ou terminar o cadastro.
            path: "convite",
            loader: carregarConvite,
            // Sem revalidar: uma nova leitura com a tela aberta já não teria o convite, gasto na primeira.
            shouldRevalidate: () => false,
            lazy: async () => ({
              Component: (await import("../telas/encontrar/EntrarPorConvite")).EntrarPorConvite,
            }),
          },
          criarRotaAdmin(),
          { path: "*", Component: NaoEncontrada },
        ],
        caminhoDaCarga,
      ),
    },
  ];
}

type ModuloAdmin = typeof import("../admin/rotas");

let moduloAdminCarregado: ModuloAdmin | null = null;

function telaAdmin(escolher: (modulo: ModuloAdmin) => ComponentType): ComponentType {
  return function RotaAdmin() {
    if (moduloAdminCarregado === null) {
      throw new Error("Módulo administrativo não carregado");
    }
    const Componente = escolher(moduloAdminCarregado);
    return <Componente />;
  };
}

function criarRotaAdmin(): RouteObject {
  return {
    path: "admin",
    lazy: async () => {
      const modulo = await import("../admin/rotas");
      moduloAdminCarregado = modulo;
      const { AdminCasca, ProvedorDeNavegacaoAdmin } = modulo;
      function AdminCascaDaRota() {
        const localizacao = useLocation();
        const navegarRouter = useNavigate();
        const parametros = useParams();
        const valor = useMemo(
          () => ({
            caminhoAtual: localizacao.pathname,
            Link,
            Outlet,
            navegar: (para: string, opcoes?: { replace?: boolean }) => {
              void navegarRouter(para, opcoes);
            },
            parametroId: () => parametros.id ?? "",
          }),
          [localizacao.pathname, navegarRouter, parametros.id],
        );
        return (
          <ProvedorDeNavegacaoAdmin valor={valor}>
            <AdminCasca />
          </ProvedorDeNavegacaoAdmin>
        );
      }
      return { Component: AdminCascaDaRota };
    },
    children: [
      { index: true, Component: telaAdmin((m) => m.ResumoDaRota) },
      { path: "denuncias", Component: telaAdmin((m) => m.DenunciasDaRota) },
      { path: "denuncias/:id", Component: telaAdmin((m) => m.DenunciaDaRota) },
      { path: "fotos", Component: telaAdmin((m) => m.FotosDaRota) },
      { path: "denuncias-publicas", Component: telaAdmin((m) => m.DenunciasPublicasDaRota) },
      { path: "recursos", Component: telaAdmin((m) => m.RecursosDaRota) },
      { path: "casos", Component: telaAdmin((m) => m.CasosDaRota) },
      { path: "casos/:id", Component: telaAdmin((m) => m.CasoDaRota) },
      { path: "auditoria", Component: telaAdmin((m) => m.AuditoriaDaRota) },
      { path: "piloto", Component: telaAdmin((m) => m.PilotoDaRota) },
      { path: "metricas", Component: telaAdmin((m) => m.MetricasDaRota) },
      { path: "*", Component: telaAdmin((m) => m.NaoEncontradaAdmin) },
    ],
  };
}
