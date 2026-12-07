import { type ReactElement, type SyntheticEvent, useCallback, useId, useState } from "react";
import { ErroHttp } from "../api/http";
import {
  BOTAO_PERIGO,
  BOTAO_PRIMARIO,
  BOTAO_SECUNDARIO_SEM_MARGEM,
  ENTRADA_DE_TEXTO,
  ERRO_DE_CAMPO,
  ROTULO,
  TITULO_DA_CASCA,
  seDisponivel,
} from "../componentes/estilos";
import { TITULO_DE_SECAO } from "../componentes/estilosDaCasca";
import { alterarCadastroPilotoAdmin, alterarCapacidadePilotoAdmin, obterMetricasAdmin, obterPilotoAdmin } from "./api";
import { DialogoDeDecisao } from "./DialogoDeDecisao";
import { intervaloParaPeriodo } from "./metricasUtil";
import { EstadoDeCarregamento, EstadoDeErro } from "./ui";
import { useConsultaAdmin } from "./useConsultaAdmin";

function formatarEsperaDesde(iso: string | null, agoraMs: number): string {
  if (iso === null) {
    return "Sem espera";
  }
  const instante = Date.parse(iso);
  if (Number.isNaN(instante)) {
    return iso;
  }
  const minutos = Math.max(0, Math.floor((agoraMs - instante) / 60_000));
  if (minutos < 1) {
    return "Menos de 1 min";
  }
  if (minutos < 60) {
    return `${String(minutos)} min`;
  }
  const horas = Math.floor(minutos / 60);
  const resto = minutos % 60;
  return resto === 0 ? `${String(horas)} h` : `${String(horas)} h ${String(resto)} min`;
}

function mensagemDeErro(erro: unknown, padrao: string): string {
  if (erro instanceof ErroHttp && erro.mensagem !== null) {
    return erro.mensagem;
  }
  return padrao;
}

/**
 * Painel de controle ao vivo do piloto: abertura/fechamento de cadastro, ajuste da capacidade
 * simultânea (1–50), indicadores de ocupação/fila e recomendação discreta de capacidade.
 */
export function PilotoTela(): ReactElement {
  const { dados: piloto, carregando, erro, agoraMs, recarregar } = useConsultaAdmin(obterPilotoAdmin);

  const [capacidadeTexto, definirCapacidadeTexto] = useState("");
  const [capacidadeSincronizada, definirCapacidadeSincronizada] = useState<number | null>(null);
  const [erroCapacidade, definirErroCapacidade] = useState("");
  const [salvandoCapacidade, definirSalvandoCapacidade] = useState(false);

  const [dialogoAbrirAberto, definirDialogoAbrirAberto] = useState(false);
  const [alterandoCadastro, definirAlterandoCadastro] = useState(false);
  const [erroCadastro, definirErroCadastro] = useState("");
  const [avisoSucesso, definirAvisoSucesso] = useState("");

  const buscarRecomendacao = useCallback(async () => {
    const { de, ate } = intervaloParaPeriodo(7);
    try {
      const metricas = await obterMetricasAdmin(de, ate);
      return metricas.recomendacaoDeCapacidade;
    } catch {
      return null;
    }
  }, []);

  const { dados: recomendacao, recarregar: recarregarRecomendacao } = useConsultaAdmin(buscarRecomendacao);

  const idCapacidade = useId();
  const idErroCapacidade = useId();

  if (piloto !== null && piloto.maximoSimultaneos !== capacidadeSincronizada) {
    definirCapacidadeSincronizada(piloto.maximoSimultaneos);
    definirCapacidadeTexto(String(piloto.maximoSimultaneos));
  }

  function atualizarTudo(): void {
    recarregar();
    recarregarRecomendacao();
  }

  async function confirmarAbertura(): Promise<void> {
    if (alterandoCadastro) {
      return;
    }
    definirAlterandoCadastro(true);
    definirErroCadastro("");
    definirAvisoSucesso("");
    try {
      await alterarCadastroPilotoAdmin(true);
      definirDialogoAbrirAberto(false);
      definirAvisoSucesso("Cadastro aberto para novas pessoas.");
      atualizarTudo();
    } catch (causa) {
      definirErroCadastro(mensagemDeErro(causa, "Não foi possível abrir o cadastro."));
    } finally {
      definirAlterandoCadastro(false);
    }
  }

  async function fecharCadastro(): Promise<void> {
    if (alterandoCadastro) {
      return;
    }
    definirAlterandoCadastro(true);
    definirErroCadastro("");
    definirAvisoSucesso("");
    try {
      await alterarCadastroPilotoAdmin(false);
      definirAvisoSucesso("Cadastro fechado.");
      atualizarTudo();
    } catch (causa) {
      definirErroCadastro(mensagemDeErro(causa, "Não foi possível fechar o cadastro."));
    } finally {
      definirAlterandoCadastro(false);
    }
  }

  async function salvarCapacidadeValor(valor: number): Promise<void> {
    if (salvandoCapacidade) {
      return;
    }
    definirSalvandoCapacidade(true);
    definirErroCapacidade("");
    definirAvisoSucesso("");
    try {
      await alterarCapacidadePilotoAdmin(valor);
      definirCapacidadeTexto(String(valor));
      definirCapacidadeSincronizada(valor);
      definirAvisoSucesso(`Capacidade atualizada para ${String(valor)} encontros simultâneos.`);
      atualizarTudo();
    } catch (causa) {
      definirErroCapacidade(mensagemDeErro(causa, "Não foi possível atualizar a capacidade."));
    } finally {
      definirSalvandoCapacidade(false);
    }
  }

  function submeterCapacidade(evento: SyntheticEvent<HTMLFormElement>): void {
    evento.preventDefault();
    const limpo = capacidadeTexto.trim();
    const valor = limpo === "" ? Number.NaN : Number(limpo);
    if (!Number.isInteger(valor) || valor < 1 || valor > 50) {
      definirErroCapacidade("A capacidade vai de 1 a 50 encontros.");
      return;
    }
    void salvarCapacidadeValor(valor);
  }

  return (
    <section aria-labelledby="titulo-piloto" className="grid gap-(--e-5)">
      <title>Piloto · Moderação | Duora</title>
      <div className="flex flex-wrap items-center justify-between gap-(--e-3)">
        <div>
          <h1 id="titulo-piloto" className={TITULO_DA_CASCA}>
            Controle do piloto
          </h1>
          <p className="mt-(--e-1) mb-0 text-texto-2">Abertura do cadastro, limite de encontros simultâneos e fila.</p>
        </div>
        <button type="button" className={BOTAO_SECUNDARIO_SEM_MARGEM} onClick={atualizarTudo}>
          Atualizar
        </button>
      </div>

      {avisoSucesso !== "" && (
        <p
          role="status"
          aria-live="polite"
          className="m-0 p-(--e-3) rounded-(--raio) border border-verde-agua/50 bg-noite-950 text-verde-agua text-[0.9375rem] font-semibold"
        >
          {avisoSucesso}
        </p>
      )}

      {carregando && piloto === null && <EstadoDeCarregamento texto="Carregando estado do piloto…" />}
      {erro !== null && (
        <EstadoDeErro mensagem="Não foi possível carregar o estado do piloto." aoTentarDeNovo={atualizarTudo} />
      )}

      {piloto !== null && (
        <>
          <div className="grid gap-(--e-3) sm:grid-cols-3">
            <div className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-1)">
              <span className="text-[0.875rem] text-texto-3">Encontros ativos</span>
              <span className="font-titulo text-[2rem] font-semibold tabular-nums text-marfim">
                {String(piloto.encontrosAtivos)}
              </span>
            </div>
            <div className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-1)">
              <span className="text-[0.875rem] text-texto-3">Aguardando vaga</span>
              <span className="font-titulo text-[2rem] font-semibold tabular-nums text-marfim">
                {String(piloto.aguardandoVaga)}
              </span>
            </div>
            <div className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-1)">
              <span className="text-[0.875rem] text-texto-3">Espera mais longa</span>
              <span className="font-titulo text-[1.5rem] font-semibold tabular-nums text-marfim">
                {formatarEsperaDesde(piloto.esperaMaisLonga, agoraMs)}
              </span>
            </div>
          </div>

          <div className="grid gap-(--e-4) lg:grid-cols-2">
            <section
              aria-labelledby="titulo-cadastro-piloto"
              className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-4) content-between"
            >
              <div className="grid gap-(--e-2)">
                <div className="flex flex-wrap items-center justify-between gap-(--e-2)">
                  <h2 id="titulo-cadastro-piloto" className={TITULO_DE_SECAO}>
                    Cadastro
                  </h2>
                  <span
                    className={[
                      "inline-flex items-center px-2.5 py-0.5 rounded-md text-[0.75rem] font-semibold",
                      piloto.cadastroAberto
                        ? "border border-verde-agua/60 bg-noite-950 text-verde-agua"
                        : "border border-ceu-600 bg-noite-950 text-texto-2",
                    ].join(" ")}
                  >
                    {piloto.cadastroAberto ? "Aberto" : "Fechado"}
                  </span>
                </div>
                <p className="m-0 text-texto-2 text-[0.9375rem] leading-[1.5]">
                  {piloto.cadastroAberto
                    ? "Qualquer pessoa pode criar uma conta no Duora."
                    : "Apenas contas convidadas para teste podem entrar agora."}
                </p>
                {erroCadastro !== "" && !dialogoAbrirAberto && (
                  <p role="alert" className={ERRO_DE_CAMPO}>
                    {erroCadastro}
                  </p>
                )}
              </div>

              <div className="flex flex-wrap items-center gap-(--e-3)">
                {piloto.cadastroAberto ? (
                  <button
                    type="button"
                    className={BOTAO_PERIGO}
                    aria-disabled={alterandoCadastro ? true : undefined}
                    onClick={seDisponivel(alterandoCadastro, () => {
                      void fecharCadastro();
                    })}
                  >
                    {alterandoCadastro ? "Fechando…" : "Fechar cadastro"}
                  </button>
                ) : (
                  <button
                    type="button"
                    className={BOTAO_PRIMARIO}
                    aria-disabled={alterandoCadastro ? true : undefined}
                    onClick={seDisponivel(alterandoCadastro, () => {
                      definirErroCadastro("");
                      definirDialogoAbrirAberto(true);
                    })}
                  >
                    Abrir cadastro
                  </button>
                )}
              </div>
            </section>

            <section
              aria-labelledby="titulo-capacidade-piloto"
              className="p-(--e-5) rounded-(--raio) border border-ceu-600 bg-noite-800 grid gap-(--e-4) content-between"
            >
              <form noValidate onSubmit={submeterCapacidade} className="grid gap-(--e-4)">
                <div className="grid gap-(--e-2)">
                  <div className="flex flex-wrap items-center justify-between gap-(--e-2)">
                    <h2 id="titulo-capacidade-piloto" className={TITULO_DE_SECAO}>
                      Capacidade simultânea
                    </h2>
                    <span className="text-[0.875rem] text-texto-3 tabular-nums">
                      Atual: {String(piloto.maximoSimultaneos)}
                    </span>
                  </div>
                  <p className="m-0 text-texto-2 text-[0.9375rem] leading-[1.5]">
                    Limite entre 1 e 50 encontros ao mesmo tempo. Reduzir não encerra encontros já iniciados.
                  </p>
                </div>

                <div className="grid gap-(--e-2)">
                  <label htmlFor={idCapacidade} className={ROTULO}>
                    Máximo de encontros simultâneos
                  </label>
                  <div className="flex flex-wrap items-start gap-(--e-3)">
                    <input
                      id={idCapacidade}
                      type="number"
                      min={1}
                      max={50}
                      step={1}
                      inputMode="numeric"
                      value={capacidadeTexto}
                      aria-invalid={erroCapacidade !== "" ? true : undefined}
                      aria-describedby={erroCapacidade !== "" ? idErroCapacidade : undefined}
                      className={`${ENTRADA_DE_TEXTO} w-32 tabular-nums`}
                      onChange={(evento) => {
                        definirCapacidadeTexto(evento.target.value);
                        if (erroCapacidade !== "") {
                          definirErroCapacidade("");
                        }
                      }}
                    />
                    <button
                      type="submit"
                      className={BOTAO_PRIMARIO}
                      aria-disabled={salvandoCapacidade ? true : undefined}
                    >
                      {salvandoCapacidade ? "Salvando…" : "Salvar"}
                    </button>
                  </div>
                  <p id={idErroCapacidade} role="alert" aria-live="polite" className={ERRO_DE_CAMPO}>
                    {erroCapacidade}
                  </p>
                </div>
              </form>
            </section>
          </div>

          {recomendacao !== null && (
            <aside
              aria-label="Recomendação de capacidade"
              className="p-(--e-4) rounded-(--raio) border border-ambar/60 bg-noite-950 flex flex-wrap items-center justify-between gap-(--e-3)"
            >
              <p className="m-0 text-marfim text-[0.9375rem]">
                Recomendação: subir para <strong className="text-ambar tabular-nums">{String(recomendacao)}</strong>{" "}
                encontros simultâneos.
              </p>
              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                aria-disabled={salvandoCapacidade ? true : undefined}
                onClick={seDisponivel(salvandoCapacidade, () => {
                  void salvarCapacidadeValor(recomendacao);
                })}
              >
                Aplicar {String(recomendacao)}
              </button>
            </aside>
          )}
        </>
      )}

      <DialogoDeDecisao
        aberto={dialogoAbrirAberto}
        titulo="Abrir cadastro"
        texto="Abrir o cadastro para qualquer pessoa?"
        acao="Confirmar"
        perigosa={false}
        ocultarNota
        enviando={alterandoCadastro}
        erro={erroCadastro}
        aoConfirmar={() => {
          void confirmarAbertura();
        }}
        aoCancelar={() => {
          definirDialogoAbrirAberto(false);
          definirErroCadastro("");
        }}
      />
    </section>
  );
}
