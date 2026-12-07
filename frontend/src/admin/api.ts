import { requisitarHttp } from "../api/http";

export type Severidade = "P0" | "P1" | "P2";

export type MotivoDenuncia = "PARECE_MENOR" | "IMAGEM_SENSIVEL" | "ASSEDIO" | "SPAM_OU_GOLPE" | "OUTRO";

export type EstadoConta = "PENDENTE" | "AGUARDANDO_VERIFICACAO" | "ATIVA" | "SUSPENSA" | "BANIDA" | "EXCLUIDA";

export type OrigemCasoAbuso = "CLOUDFLARE" | "ADMIN" | "DENUNCIA";

export interface EuAdmin {
  admin: boolean;
}

export interface EstadoDaFila {
  p0Pendentes: number;
  p1Pendentes: number;
  p2Pendentes: number;
  fotosPendentes: number;
  recursosPendentes: number;
  denunciasPublicasPendentes: number;
  casosAbertos: number;
  vencidas: number;
  maisAntigaPendente: string | null;
  proximoPrazo: string | null;
}

export interface DenunciaNaFila {
  id: string;
  motivo: MotivoDenuncia;
  severidade: Severidade;
  origem: string;
  denunciadoApelido: string;
  criadaEm: string;
  prazo: string;
  vencida: boolean;
  contexto: string;
}

export interface SegmentoVisao {
  tipo: string;
  texto: string;
  url?: string | null;
  dominio: string | null;
}

export interface ItemRevisado {
  id: string;
  tipo: string;
  segmentos: SegmentoVisao[];
  imagemId: string | null;
  criadoEm: string;
}

export interface ConteudoParaRevisao {
  disponivel: boolean;
  contexto: string;
  cenario: string | null;
  itens: ItemRevisado[];
}

export interface DetalheDaDenuncia {
  id: string;
  motivo: MotivoDenuncia;
  severidade: Severidade;
  origem: string;
  detalhe: string | null;
  denunciadoApelido: string;
  denunciadoFotoBorrada: string | null;
  denuncianteApelido: string;
  situacaoDoDenunciado: EstadoConta;
  outrasPendentesContraODenunciado: number;
  criadaEm: string;
  prazo: string;
  vencida: boolean;
  clipeDuracaoMs: number | null;
  conteudo: ConteudoParaRevisao;
}

export interface ResultadoDaAcao {
  situacao: string;
  contaBanida: boolean;
  contaReativada: boolean;
}

export interface FotoNaFilaAdmin {
  id: string;
  contaId: string;
  apelido: string;
  enviadaEm: string;
  prazo: string;
  vencida: boolean;
}

export interface DenunciaPublicaNaFila {
  id: string;
  motivo: string;
  severidade: Severidade;
  descricao: string;
  referencia: string | null;
  emailContato: string | null;
  criadaEm: string;
  prazo: string;
  vencida: boolean;
}

export interface RecursoNaFilaAdmin {
  id: string;
  contaId: string;
  apelido: string;
  texto: string;
  motivoBanimento: string;
  regraTexto: string;
  denunciaId: string | null;
  banidaEm: string;
  enviadoEm: string;
  liberadoParaDecisaoEm: string;
  prazo: string;
  vencida: boolean;
}

export interface CasoNaFilaAdmin {
  id: string;
  imagemId: string;
  origem: OrigemCasoAbuso;
  contaSuspeita: string | null;
  denunciaId: string | null;
  protocolo: string | null;
  reportadoEm: string | null;
  materialApagadoEm: string | null;
  criadoEm: string;
}

export type DetalheDoCasoAdmin = CasoNaFilaAdmin;

export interface AbrirCasoEntrada {
  imagemId: string;
  origem: OrigemCasoAbuso;
  contaSuspeita?: string;
  denunciaId?: string;
}

export interface CasoAbertoResposta {
  id: string;
}

export interface RegistroDeAuditoria {
  seq: number;
  adminApelido: string;
  tipo: string;
  alvoApelido: string | null;
  referencia: string | null;
  nota: string | null;
  criadaEm: string;
}

export interface PaginaDeAuditoria {
  itens: RegistroDeAuditoria[];
  proximaAntesDe: number | null;
}

export interface EstadoDoPiloto {
  cadastroAberto: boolean;
  maximoSimultaneos: number;
  encontrosAtivos: number;
  aguardandoVaga: number;
  esperaMaisLonga: string | null;
}

export type ResultadoDoCriterio = "AMOSTRA_INSUFICIENTE" | "VALIDADO" | "PARCIAL" | "NAO_VALIDADO";

export interface AvaliacaoDoPiloto {
  resultado: ResultadoDoCriterio;
  sugestao: string;
  alertas: string[];
  encontrosFaltantes: number;
  respostasFaltantes: number;
  semanasDecorridas: number;
}

export interface LinhaDeMetricas {
  dia: string;
  valores: Record<string, number>;
}

export interface MetricasDoPilotoResposta {
  dias: LinhaDeMetricas[];
  hoje: LinhaDeMetricas;
  totais: Record<string, number>;
  avaliacao: AvaliacaoDoPiloto;
  recomendacaoDeCapacidade: number | null;
}

const CABECALHOS_POST_ADMIN: Record<string, string> = {
  "X-Duora-Origem": "1",
};

function corpoComNota(nota?: string): { nota?: string } {
  const limpa = nota?.trim();
  return limpa !== undefined && limpa !== "" ? { nota: limpa } : {};
}

async function postarAdmin<T>(caminho: string, corpo?: unknown): Promise<T> {
  const resposta = await requisitarHttp("POST", caminho, {
    corpo,
    cabecalhos: CABECALHOS_POST_ADMIN,
  });
  return resposta.dados as T;
}

async function putAdmin(caminho: string, corpo: unknown): Promise<void> {
  await requisitarHttp("PUT", caminho, {
    corpo,
    cabecalhos: CABECALHOS_POST_ADMIN,
  });
}

async function obterAdmin<T>(caminho: string): Promise<T> {
  const resposta = await requisitarHttp("GET", caminho);
  return resposta.dados as T;
}

export function verificarEuAdmin(): Promise<EuAdmin> {
  return obterAdmin<EuAdmin>("/admin/eu");
}

export function obterResumoAdmin(): Promise<EstadoDaFila> {
  return obterAdmin<EstadoDaFila>("/admin/resumo");
}

export function listarDenunciasAdmin(pagina = 0): Promise<DenunciaNaFila[]> {
  return obterAdmin<DenunciaNaFila[]>(`/admin/denuncias?pagina=${String(pagina)}`);
}

export function obterDetalheDenunciaAdmin(id: string): Promise<DetalheDaDenuncia> {
  return obterAdmin<DetalheDaDenuncia>(`/admin/denuncias/${encodeURIComponent(id)}`);
}

export function confirmarDenunciaAdmin(id: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/denuncias/${encodeURIComponent(id)}/confirmar`, corpoComNota(nota));
}

export function descartarDenunciaAdmin(id: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/denuncias/${encodeURIComponent(id)}/descartar`, corpoComNota(nota));
}

export function urlImagemDenuncia(denunciaId: string, imagemId: string, variante: "borrada" | "nitida"): string {
  return `/api/admin/denuncias/${encodeURIComponent(denunciaId)}/imagens/${encodeURIComponent(imagemId)}/${variante}`;
}

export function urlClipeDenuncia(denunciaId: string): string {
  return `/api/admin/denuncias/${encodeURIComponent(denunciaId)}/clipe`;
}

export function listarFotosAdmin(pagina = 0): Promise<FotoNaFilaAdmin[]> {
  return obterAdmin<FotoNaFilaAdmin[]>(`/admin/fotos?pagina=${String(pagina)}`);
}

export function urlFotoNitidaAdmin(fotoId: string): string {
  return `/api/admin/fotos/${encodeURIComponent(fotoId)}/nitida`;
}

export function aprovarFotoAdmin(fotoId: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/fotos/${encodeURIComponent(fotoId)}/aprovar`, {});
}

export function recusarFotoAdmin(fotoId: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/fotos/${encodeURIComponent(fotoId)}/recusar`, corpoComNota(nota));
}

export function recusarEBanirFotoAdmin(fotoId: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/fotos/${encodeURIComponent(fotoId)}/recusar-e-banir`, corpoComNota(nota));
}

export function listarDenunciasPublicasAdmin(pagina = 0): Promise<DenunciaPublicaNaFila[]> {
  return obterAdmin<DenunciaPublicaNaFila[]>(`/admin/denuncias-publicas?pagina=${String(pagina)}`);
}

export function resolverDenunciaPublicaAdmin(id: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(
    `/admin/denuncias-publicas/${encodeURIComponent(id)}/resolver`,
    corpoComNota(nota),
  );
}

export function listarRecursosAdmin(pagina = 0): Promise<RecursoNaFilaAdmin[]> {
  return obterAdmin<RecursoNaFilaAdmin[]>(`/admin/recursos?pagina=${String(pagina)}`);
}

export function manterRecursoAdmin(id: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/recursos/${encodeURIComponent(id)}/manter`, corpoComNota(nota));
}

export function reverterRecursoAdmin(id: string, nota?: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/recursos/${encodeURIComponent(id)}/reverter`, corpoComNota(nota));
}

export function listarCasosAdmin(pagina = 0): Promise<CasoNaFilaAdmin[]> {
  return obterAdmin<CasoNaFilaAdmin[]>(`/admin/casos?pagina=${String(pagina)}`);
}

export function abrirCasoAdmin(entrada: AbrirCasoEntrada): Promise<CasoAbertoResposta> {
  return postarAdmin<CasoAbertoResposta>("/admin/casos", entrada);
}

export function obterCasoAdmin(id: string): Promise<DetalheDoCasoAdmin> {
  return obterAdmin<DetalheDoCasoAdmin>(`/admin/casos/${encodeURIComponent(id)}`);
}

export function urlImagemCasoAdmin(id: string): string {
  return `/api/admin/casos/${encodeURIComponent(id)}/imagem`;
}

export function obterPacoteCasoAdmin(id: string): Promise<unknown> {
  return obterAdmin<unknown>(`/admin/casos/${encodeURIComponent(id)}/pacote`);
}

export function registrarReporteCasoAdmin(id: string, protocolo: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/casos/${encodeURIComponent(id)}/reporte`, {
    protocolo: protocolo.trim(),
  });
}

export function apagarMaterialCasoAdmin(id: string): Promise<ResultadoDaAcao> {
  return postarAdmin<ResultadoDaAcao>(`/admin/casos/${encodeURIComponent(id)}/apagar-material`, {});
}

export function listarAuditoriaAdmin(antesDe?: number | null): Promise<PaginaDeAuditoria> {
  const query = antesDe !== undefined && antesDe !== null ? `?antesDe=${String(antesDe)}` : "";
  return obterAdmin<PaginaDeAuditoria>(`/admin/auditoria${query}`);
}

export function obterPilotoAdmin(): Promise<EstadoDoPiloto> {
  return obterAdmin<EstadoDoPiloto>("/admin/piloto");
}

export function alterarCadastroPilotoAdmin(aberto: boolean): Promise<void> {
  return putAdmin("/admin/piloto/cadastro", { aberto });
}

export function alterarCapacidadePilotoAdmin(maximo: number): Promise<void> {
  return putAdmin("/admin/piloto/capacidade", { maximo });
}

export function obterMetricasAdmin(de: string, ate: string): Promise<MetricasDoPilotoResposta> {
  const params = new URLSearchParams({ de, ate });
  return obterAdmin<MetricasDoPilotoResposta>(`/admin/metricas?${params.toString()}`);
}
