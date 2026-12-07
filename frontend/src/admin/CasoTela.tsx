import { useCallback, useId, useState, type ReactElement, type SubmitEvent } from "react";
import { ErroHttp } from "../api/http";
import {
  BOTAO_PERIGO,
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  CAMPO,
  ENTRADA_DE_TEXTO,
  ERRO_DE_CAMPO,
  ROTULO,
  TITULO_DA_CASCA,
  seDisponivel,
} from "../componentes/estilos";
import { LINK_DE_SAIDA, TITULO_DE_SECAO } from "../componentes/estilosDaCasca";
import {
  apagarMaterialCasoAdmin,
  obterCasoAdmin,
  obterPacoteCasoAdmin,
  registrarReporteCasoAdmin,
  urlImagemCasoAdmin,
} from "./api";
import { DialogoDeDecisao } from "./DialogoDeDecisao";
import { formatarDataHora } from "./formatacao";
import { AdminLink, useAdminParametroId } from "./navegacao";
import { EstadoDeCarregamento, EstadoDeErro, SeloDeSeveridade } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

export function CasoTela({ id: idProp }: { id?: string } = {}): ReactElement {
  const idDaRota = useAdminParametroId();
  const casoId = idProp ?? idDaRota;

  const buscar = useCallback(() => {
    if (casoId === "") {
      return Promise.reject(new Error("Caso não informado."));
    }
    return obterCasoAdmin(casoId);
  }, [casoId]);

  const { dados: caso, carregando, erro, recarregar } = useConsultaAdmin(buscar);

  const [aviso, definirAviso] = useState<string | null>(null);
  const [imagemVisivel, definirImagemVisivel] = useState(false);
  const [pacoteJson, definirPacoteJson] = useState<string | null>(null);

  const [protocolo, definirProtocolo] = useState("");
  const [salvandoReporte, definirSalvandoReporte] = useState(false);
  const [erroReporte, definirErroReporte] = useState<string | null>(null);

  const [confirmarApagar, definirConfirmarApagar] = useState(false);
  const [apagando, definirApagando] = useState(false);
  const [erroApagar, definirErroApagar] = useState<string | null>(null);

  const idProtocolo = useId();

  async function enviarReporte(evento: SubmitEvent<HTMLFormElement>): Promise<void> {
    evento.preventDefault();
    if (caso === null || salvandoReporte) {
      return;
    }
    const limpo = protocolo.trim();
    if (limpo === "") {
      definirErroReporte("Informe o protocolo da denúncia.");
      return;
    }
    definirSalvandoReporte(true);
    definirErroReporte(null);
    try {
      await registrarReporteCasoAdmin(caso.id, limpo);
      definirAviso("Protocolo de reporte registrado.");
      definirProtocolo("");
      recarregar();
    } catch (causa: unknown) {
      definirErroReporte(
        causa instanceof ErroHttp && causa.mensagem !== null
          ? causa.mensagem
          : "Não foi possível registrar o protocolo.",
      );
    } finally {
      definirSalvandoReporte(false);
    }
  }

  async function carregarPacote(): Promise<void> {
    if (caso === null) {
      return;
    }
    try {
      const pacote = await obterPacoteCasoAdmin(caso.id);
      definirPacoteJson(JSON.stringify(pacote, null, 2));
    } catch {
      definirAviso("Não foi possível carregar o pacote de metadados.");
    }
  }

  async function executarApagarMaterial(): Promise<void> {
    if (caso === null || apagando) {
      return;
    }
    definirApagando(true);
    definirErroApagar(null);
    try {
      await apagarMaterialCasoAdmin(caso.id);
      definirConfirmarApagar(false);
      definirImagemVisivel(false);
      definirAviso("Material preservado apagado permanentemente.");
      recarregar();
    } catch (causa: unknown) {
      definirErroApagar(
        causa instanceof ErroHttp && causa.mensagem !== null ? causa.mensagem : "Não foi possível apagar o material.",
      );
    } finally {
      definirApagando(false);
    }
  }

  const podeApagar = caso !== null && caso.reportadoEm !== null && caso.materialApagadoEm === null;

  return (
    <section aria-labelledby="titulo-caso" className="grid gap-(--e-5)">
      <title>Caso · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <h1 id="titulo-caso" className={TITULO_DA_CASCA}>
          Caso de abuso infantil
        </h1>
        <AdminLink to="/admin/casos" className={LINK_DE_SAIDA}>
          Voltar aos casos
        </AdminLink>
      </div>

      {aviso !== null && (
        <div role="status" className="p-(--e-4) rounded-(--raio) border border-verde-agua bg-noite-950 text-verde-agua">
          {aviso}
        </div>
      )}

      {carregando && caso === null && <EstadoDeCarregamento texto="Carregando caso…" />}
      {erro !== null && <EstadoDeErro mensagem="Não foi possível carregar o caso." aoTentarDeNovo={recarregar} />}

      {caso !== null && (
        <div className="grid gap-(--e-5) lg:grid-cols-[1.2fr_1fr] items-start">
          <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-4)">
            <div className="flex flex-wrap items-center gap-(--e-2)">
              <SeloDeSeveridade severidade="P0" />
              <strong className="text-marfim">Origem: {caso.origem}</strong>
            </div>

            <dl className="m-0 grid gap-(--e-2) text-[0.9375rem]">
              <div className="flex flex-wrap justify-between gap-(--e-2)">
                <dt className="text-texto-3">ID do caso</dt>
                <dd className="m-0 text-marfim break-all">{caso.id}</dd>
              </div>
              <div className="flex flex-wrap justify-between gap-(--e-2)">
                <dt className="text-texto-3">ID da imagem</dt>
                <dd className="m-0 text-texto-2 break-all">{caso.imagemId}</dd>
              </div>
              {caso.contaSuspeita !== null && (
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Conta suspeita</dt>
                  <dd className="m-0 text-texto-2 break-all">{caso.contaSuspeita}</dd>
                </div>
              )}
              {caso.denunciaId !== null && (
                <div className="flex flex-wrap justify-between gap-(--e-2)">
                  <dt className="text-texto-3">Denúncia associada</dt>
                  <dd className="m-0">
                    <AdminLink
                      to={`/admin/denuncias/${encodeURIComponent(caso.denunciaId)}`}
                      className="text-ambar underline underline-offset-4"
                    >
                      {caso.denunciaId}
                    </AdminLink>
                  </dd>
                </div>
              )}
              <div className="flex flex-wrap justify-between gap-(--e-2)">
                <dt className="text-texto-3">Criado em</dt>
                <dd className="m-0 text-texto-2">{formatarDataHora(caso.criadoEm)}</dd>
              </div>
              <div className="flex flex-wrap justify-between gap-(--e-2)">
                <dt className="text-texto-3">Reporte registrado</dt>
                <dd className="m-0 text-marfim">
                  {caso.reportadoEm !== null
                    ? `${caso.protocolo ?? ""} (${formatarDataHora(caso.reportadoEm)})`
                    : "Pendente"}
                </dd>
              </div>
              <div className="flex flex-wrap justify-between gap-(--e-2)">
                <dt className="text-texto-3">Material preservado</dt>
                <dd className="m-0 text-marfim">
                  {caso.materialApagadoEm !== null
                    ? `Apagado em ${formatarDataHora(caso.materialApagadoEm)}`
                    : "Restrito e preservado"}
                </dd>
              </div>
            </dl>

            <div className="pt-(--e-3) border-t border-ceu-600 grid gap-(--e-3) justify-items-start">
              {caso.materialApagadoEm === null ? (
                <>
                  <button
                    type="button"
                    className={BOTAO_SECUNDARIO_SEM_MARGEM}
                    aria-pressed={imagemVisivel}
                    onClick={() => {
                      definirImagemVisivel((visivel) => !visivel);
                    }}
                  >
                    {imagemVisivel ? "Ocultar imagem" : "Ver imagem"}
                  </button>
                  {imagemVisivel && (
                    <img
                      src={urlImagemCasoAdmin(caso.id)}
                      alt="Material preservado para reporte oficial"
                      className="max-w-full max-h-96 rounded-(--raio) border border-coral object-contain bg-noite-950"
                    />
                  )}
                </>
              ) : (
                <p className="m-0 text-texto-3">O material preservado já foi apagado.</p>
              )}

              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                onClick={() => {
                  void carregarPacote();
                }}
              >
                Obter pacote de metadados
              </button>
              {pacoteJson !== null && (
                <pre className="w-full overflow-x-auto p-(--e-3) rounded-(--raio) border border-ceu-600 bg-noite-950 text-[0.8125rem] text-texto-2">
                  {pacoteJson}
                </pre>
              )}
            </div>
          </div>

          <aside className="grid gap-(--e-4)">
            <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-950 grid gap-(--e-3)">
              <h2 className={TITULO_DE_SECAO}>Orientações de reporte</h2>
              <p className="m-0 text-texto-2 leading-[1.5]">
                Faça o reporte pela Denúncia Online da Polícia Federal ou pela SaferNet e registre aqui o protocolo.
              </p>
              <ul role="list" className="m-0 p-0 list-none grid gap-(--e-2)">
                <li>
                  <a
                    href="https://servicos.dpf.gov.br/ferramentas/mobile/denuncia.html"
                    target="_blank"
                    rel="noopener noreferrer"
                    className="text-ambar underline underline-offset-4 hover:text-ambar-claro"
                  >
                    Denúncia Online da Polícia Federal
                  </a>
                </li>
                <li>
                  <a
                    href="https://new.safernet.org.br/denuncie"
                    target="_blank"
                    rel="noopener noreferrer"
                    className="text-ambar underline underline-offset-4 hover:text-ambar-claro"
                  >
                    Central Nacional de Denúncias — SaferNet
                  </a>
                </li>
              </ul>

              {caso.reportadoEm === null && (
                <form
                  onSubmit={(evento) => {
                    void enviarReporte(evento);
                  }}
                  className="pt-(--e-3) border-t border-ceu-600 grid gap-(--e-3)"
                >
                  <div className={CAMPO}>
                    <label htmlFor={idProtocolo} className={ROTULO}>
                      Protocolo da denúncia
                    </label>
                    <input
                      id={idProtocolo}
                      type="text"
                      value={protocolo}
                      readOnly={salvandoReporte}
                      className={ENTRADA_DE_TEXTO}
                      placeholder="Ex.: PF-2026-000123"
                      onChange={(evento) => {
                        definirProtocolo(evento.target.value);
                        if (erroReporte !== null) {
                          definirErroReporte(null);
                        }
                      }}
                    />
                  </div>
                  {erroReporte !== null && (
                    <p role="alert" className={ERRO_DE_CAMPO}>
                      {erroReporte}
                    </p>
                  )}
                  <button type="submit" className={BOTAO_PRIMARIO} aria-disabled={salvandoReporte ? true : undefined}>
                    {salvandoReporte ? "Registrando…" : "Registrar reporte"}
                  </button>
                </form>
              )}
            </div>

            <div className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-3)">
              <h2 className="m-0 font-titulo font-semibold text-[1.125rem]">Descarte seguro</h2>
              <p className="m-0 text-[0.875rem] text-texto-2">
                Só é permitido apagar o material preservado após o registro do protocolo oficial de reporte.
              </p>
              <button
                type="button"
                disabled={!podeApagar}
                aria-disabled={!podeApagar ? true : undefined}
                className={BOTAO_PERIGO}
                onClick={seDisponivel(!podeApagar, () => {
                  definirErroApagar(null);
                  definirConfirmarApagar(true);
                })}
              >
                Apagar material
              </button>
            </div>
          </aside>
        </div>
      )}

      {caso !== null && (
        <DialogoDeDecisao
          aberto={confirmarApagar}
          titulo="Apagar material preservado"
          texto={`Confirma apagar permanentemente o material do caso (protocolo ${caso.protocolo ?? ""})?`}
          acao={apagando ? "Apagando…" : "Apagar material"}
          perigosa
          ocultarNota
          enviando={apagando}
          erro={erroApagar}
          aoCancelar={() => {
            definirConfirmarApagar(false);
            definirErroApagar(null);
          }}
          aoConfirmar={() => {
            void executarApagarMaterial();
          }}
        />
      )}
    </section>
  );
}
