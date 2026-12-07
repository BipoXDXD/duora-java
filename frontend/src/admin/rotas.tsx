import { LINK_DE_ACAO, TITULO_DA_CASCA } from "../componentes/estilos";

export { AuditoriaTela as AuditoriaDaRota } from "./AuditoriaTela";
export { CasosTela as CasosDaRota } from "./CasosTela";
export { CasoTela as CasoDaRota } from "./CasoTela";
export { DenunciasPublicasTela as DenunciasPublicasDaRota } from "./DenunciasPublicasTela";
export { DenunciasTela as DenunciasDaRota } from "./DenunciasTela";
export { DenunciaTela as DenunciaDaRota } from "./DenunciaTela";
export { FotosTela as FotosDaRota } from "./FotosTela";
export { LayoutAdmin as AdminCasca } from "./LayoutAdmin";
export { MetricasTela as MetricasDaRota } from "./MetricasTela";
export { ProvedorDeNavegacaoAdmin, type NavegacaoAdmin, type PropsLinkAdmin } from "./navegacao";
export { PilotoTela as PilotoDaRota } from "./PilotoTela";
export { RecursosTela as RecursosDaRota } from "./RecursosTela";
export { ResumoTela as ResumoDaRota } from "./ResumoTela";

export function NaoEncontradaAdmin() {
  return (
    <>
      <title>Página não encontrada · Moderação | Duora</title>
      <h1 className={TITULO_DA_CASCA}>Página não encontrada</h1>
      <p className="mt-(--e-4) mb-0 text-texto-2">Este endereço não existe no painel de moderação.</p>
      <a href="/admin" className={`mt-(--e-5) ${LINK_DE_ACAO}`}>
        Ir para o resumo
      </a>
    </>
  );
}
