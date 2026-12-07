import { useCallback, useState, type ReactElement } from "react";
import { ErroHttp } from "../api/http";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, TITULO_DA_CASCA, seDisponivel } from "../componentes/estilos";
import { LINK_DE_SAIDA, TITULO_DE_SECAO } from "../componentes/estilosDaCasca";
import { abrirCasoAdmin, confirmarDenunciaAdmin, descartarDenunciaAdmin, obterDetalheDenunciaAdmin } from "./api";
import { ConteudoRevisado } from "./ConteudoRevisado";
import { DialogoDeDecisao } from "./DialogoDeDecisao";
import { formatarDataHora, formatarIdadeEmHoras, rotuloMotivo, rotuloSituacao } from "./formatacao";
import { AdminLink, useAdminNavegar, useAdminParametroId } from "./navegacao";
import { PlayerDoClipe } from "./PlayerDoClipe";
import { EstadoDeCarregamento, EstadoDeErro, SeloDeSeveridade, SeloVencida } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

type AcaoAberta = "confirmar" | "descartar" | "abuso" | null;

export function DenunciaTela({ id: idProp }: { id?: string } = {}): ReactElement {
  const idDaRota = useAdminParametroId();
  const denunciaId = idProp ?? idDaRota;
  const navegar = useAdminNavegar();

  const buscar = useCallback(() => {
    if (denunciaId === "") {
      return Promise.reject(new Error("Denúncia não informada."));
    }
    return obterDetalheDenunciaAdmin(denunciaId);
  }, [denunciaId]);

  const { dados: detalhe, carregando, erro, agoraMs, recarregar } = useConsultaAdmin(buscar);

  const [aviso, definirAviso] = useState<string | null>(null);
  const [acaoAberta, definirAcaoAberta] = useState<AcaoAberta>(null);
  const [enviando, definirEnviando] = useState(false);
  const [erroAcao, definirErroAcao] = useState<string | null>(null);
  const [decidida, definirDecidida] = useState(false);

  const itemComImagem = detalhe?.conteudo.itens.find((item) => item.imagemId !== null) ?? null;

  async function executarDecisao(nota?: string): Promise<void> {
    if (detalhe === null || acaoAberta === null || enviando) {
      return;
    }
    definirEnviando(true);
    definirErroAcao(null);
    try {
      if (acaoAberta === "confirmar") {
        await confirmarDenunciaAdmin(detalhe.id, nota);
        definirAcaoAberta(null);
        definirDecidida(true);
        definirAviso(`Denúncia confirmada. ${detalhe.denunciadoApelido} teve a conta banida.`);
        return;
      }
      if (acaoAberta === "descartar") {
        const resultado = await descartarDenunciaAdmin(detalhe.id, nota);
        definirAcaoAberta(null);
        definirDecidida(true);
        definirAviso(resultado.contaReativada ? "Denúncia descartada e conta reativada." : "Denúncia descartada.");
        return;
      }
      if (itemComImagem?.imagemId !== null && itemComImagem?.imagemId !== undefined) {
        const caso = await abrirCasoAdmin({
          imagemId: itemComImagem.imagemId,
          origem: "DENUNCIA",
          denunciaId: detalhe.id,
        });
        definirAcaoAberta(null);
        navegar(`/admin/casos/${encodeURIComponent(caso.id)}`);
      }
    } catch (causa: unknown) {
      if (causa instanceof ErroHttp && causa.status === 409) {
        definirAcaoAberta(null);
        definirAviso("Outra pessoa já decidiu esta denúncia.");
        recarregar();
      } else if (causa instanceof ErroHttp && causa.mensagem !== null) {
        definirErroAcao(causa.mensagem);
      } else {
        definirErroAcao("Não foi possível concluir a ação. Tente novamente.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <section aria-labelledby="titulo-denuncia" className="grid gap-(--e-5)">
      <title>Análise de denúncia · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <h1 id="titulo-denuncia" className={TITULO_DA_CASCA}>
          Análise da denúncia
        </h1>
        <AdminLink to="/admin/denuncias" className={LINK_DE_SAIDA}>
          Voltar à fila de denúncias
        </AdminLink>
      </div>

      {aviso !== null && (
        <div role="status" className="p-(--e-4) rounded-(--raio) border border-verde-agua bg-noite-950 text-verde-agua">
          {aviso}
        </div>
      )}

      {carregando && detalhe === null && <EstadoDeCarregamento texto="Carregando denúncia…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar os detalhes da denúncia." aoTentarDeNovo={recarregar} />
      )}

      {detalhe !== null && (
        <div className="grid gap-(--e-5) lg:grid-cols-[1.4fr_1fr] items-start">
          <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-4)">
            <h2 className={TITULO_DE_SECAO}>Evidência do denunciado</h2>
            <ConteudoRevisado denunciaId={detalhe.id} conteudo={detalhe.conteudo} />
            {detalhe.clipeDuracaoMs !== null && (
              <PlayerDoClipe denunciaId={detalhe.id} duracaoMs={detalhe.clipeDuracaoMs} />
            )}
            {detalhe.denunciadoFotoBorrada !== null && (
              <div className="grid gap-(--e-2) justify-items-start pt-(--e-2) border-t border-ceu-600">
                <span className="text-[0.875rem] text-texto-3">Foto atual do perfil (borrada)</span>
                <img
                  src={detalhe.denunciadoFotoBorrada}
                  alt={`Foto borrada de ${detalhe.denunciadoApelido}`}
                  className="w-24 h-24 rounded-(--raio) border border-ceu-600 object-cover"
                />
              </div>
            )}
          </div>

          <aside className="grid gap-(--e-4)">
            <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-3)">
              <div className="flex flex-wrap items-center gap-(--e-2)">
                <SeloDeSeveridade severidade={detalhe.severidade} />
                {detalhe.vencida && <SeloVencida />}
                {detalhe.origem === "TRIAGEM" && (
                  <span className="inline-flex items-center px-2 py-0.5 rounded-md border border-ambar bg-noite-950 text-ambar text-[0.75rem] font-semibold">
                    Denúncia automática da triagem
                  </span>
                )}
              </div>

              <h2 className={TITULO_DE_SECAO}>{rotuloMotivo(detalhe.motivo)}</h2>

              {detalhe.detalhe !== null && detalhe.detalhe !== "" && (
                <p className="m-0 p-(--e-3) rounded-(--raio) bg-noite-950 border border-ceu-600 text-texto-2">
                  {detalhe.detalhe}
                </p>
              )}

              <dl className="m-0 grid gap-(--e-2) text-[0.9375rem]">
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Denunciado</dt>
                  <dd className="m-0 font-semibold text-marfim">{detalhe.denunciadoApelido}</dd>
                </div>
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Situação da conta</dt>
                  <dd className="m-0 text-marfim">{rotuloSituacao(detalhe.situacaoDoDenunciado)}</dd>
                </div>
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Denunciante</dt>
                  <dd className="m-0 text-texto-2">{detalhe.denuncianteApelido}</dd>
                </div>
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Criada</dt>
                  <dd className="m-0 text-texto-2">
                    {formatarIdadeEmHoras(detalhe.criadaEm, agoraMs)} ({formatarDataHora(detalhe.criadaEm)})
                  </dd>
                </div>
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Prazo</dt>
                  <dd className="m-0 text-texto-2">{formatarDataHora(detalhe.prazo)}</dd>
                </div>
              </dl>

              <p className="m-0 pt-(--e-2) border-t border-ceu-600 text-[0.9375rem] text-texto-2">
                Outras denúncias pendentes contra esta conta: {String(detalhe.outrasPendentesContraODenunciado)}
              </p>
            </div>

            <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-950 grid gap-(--e-3)">
              <h2 className="m-0 font-titulo font-semibold text-[1.125rem]">Decisão</h2>
              <p className="m-0 text-[0.875rem] text-texto-3">
                A nota interna registrada na decisão fica restrita à auditoria administrativa.
              </p>
              <div className="grid gap-(--e-3)">
                <button
                  type="button"
                  className={BOTAO_PERIGO}
                  aria-disabled={decidida ? true : undefined}
                  onClick={seDisponivel(decidida, () => {
                    definirErroAcao(null);
                    definirAcaoAberta("confirmar");
                  })}
                >
                  Confirmar e banir
                </button>
                <button
                  type="button"
                  className={BOTAO_SECUNDARIO_SEM_MARGEM}
                  aria-disabled={decidida ? true : undefined}
                  onClick={seDisponivel(decidida, () => {
                    definirErroAcao(null);
                    definirAcaoAberta("descartar");
                  })}
                >
                  Descartar
                </button>
                {itemComImagem !== null && (
                  <div className="pt-(--e-3) border-t border-ceu-600 grid gap-(--e-2)">
                    <button
                      type="button"
                      className={BOTAO_PERIGO}
                      aria-disabled={decidida ? true : undefined}
                      onClick={seDisponivel(decidida, () => {
                        definirErroAcao(null);
                        definirAcaoAberta("abuso");
                      })}
                    >
                      Suspeita de abuso infantil
                    </button>
                  </div>
                )}
              </div>
            </div>
          </aside>
        </div>
      )}

      {detalhe !== null && (
        <DialogoDeDecisao
          aberto={acaoAberta !== null}
          titulo={
            acaoAberta === "confirmar"
              ? "Confirmar denúncia e banir"
              : acaoAberta === "descartar"
                ? "Descartar denúncia"
                : "Abrir caso de abuso infantil"
          }
          texto={
            acaoAberta === "confirmar"
              ? `Confirmar a denúncia bane ${detalhe.denunciadoApelido} na hora: as sessões caem, as conexões são desfeitas e o e-mail não pode criar outra conta.`
              : acaoAberta === "descartar"
                ? detalhe.motivo === "PARECE_MENOR"
                  ? "Descartar a denúncia? A conta volta a funcionar se não houver outra denúncia desse tipo."
                  : "Descartar a denúncia?"
                : "Isso esconde a imagem de todos, preserva uma cópia restrita, suspende a conta e abre um caso P0 para reporte à Polícia Federal."
          }
          acao={
            enviando
              ? "Enviando…"
              : acaoAberta === "confirmar"
                ? "Confirmar e banir"
                : acaoAberta === "descartar"
                  ? "Descartar"
                  : "Abrir caso P0"
          }
          perigosa={acaoAberta !== "descartar"}
          ocultarNota={acaoAberta === "abuso"}
          enviando={enviando}
          erro={erroAcao}
          aoCancelar={() => {
            definirAcaoAberta(null);
            definirErroAcao(null);
          }}
          aoConfirmar={(nota) => {
            void executarDecisao(nota);
          }}
        />
      )}
    </section>
  );
}
