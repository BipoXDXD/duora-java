import type { ReactElement } from "react";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../componentes/estilos";
import type { Canal } from "../eventos/canal";
import { AvisoDoClipe } from "./clipe/AvisoDoClipe";
import { EstadoDaVoz } from "./EstadoDaVoz";
import type { ContextoDeVoz } from "./tipos";
import { type EstadoChamadaDeVoz, useChamadaDeVoz } from "./useChamadaDeVoz";
import { VOZ } from "./textos";

export interface PropsPainelDeVoz {
  contexto: ContextoDeVoz;
  apelidoDoOutro: string;
  canalEventos?: Canal;
  chamada?: EstadoChamadaDeVoz;
}

function PainelDeVozComEstado({
  contexto,
  apelidoDoOutro,
  voz,
}: {
  contexto: ContextoDeVoz;
  apelidoDoOutro: string;
  voz: EstadoChamadaDeVoz;
}): ReactElement {
  const { visao, situacao, fim } = voz;
  const participando = visao !== null && visao.estado === "ATIVA" && visao.participacao === "PROPRIA";
  const semVoz = situacao === "indisponivel" || situacao === "falhou";
  const voltou = voz.aviso === VOZ.voltou;
  const microfoneInativo = situacao !== "conectada" && !voz.meuMicrofoneLigado;

  if (!voz.suportada) {
    return (
      <section aria-label={VOZ.nome} className="rounded-(--raio) border border-ceu-600/60 bg-noite-900 p-(--e-3)">
        <p role="status" className={DICA}>
          {VOZ.semSuporte}
        </p>
      </section>
    );
  }

  return (
    <section
      aria-label={VOZ.nome}
      className="grid gap-(--e-3) rounded-(--raio) border border-ceu-600/60 bg-noite-900 p-(--e-3)"
    >
      {(situacao !== null || fim !== null) && (
        <div className="flex flex-wrap items-center gap-(--e-3)">
          <EstadoDaVoz
            situacao={situacao}
            fim={fim}
            mensagem={semVoz ? voz.erro : voltou && situacao === "conectada" ? voz.aviso : null}
          />
          {semVoz && participando && (
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-disabled={voz.ocupado || undefined}
              onClick={() => {
                if (!voz.ocupado) void voz.tentarDeNovo();
              }}
            >
              {VOZ.tentarDeNovo}
            </button>
          )}
        </div>
      )}

      {(visao === null || (visao.estado === "ATIVA" && visao.participacao === "AINDA_NAO_ENTROU")) && (
        <div className="flex flex-wrap items-center gap-(--e-3)">
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={voz.ocupado || undefined}
            onClick={() => {
              if (!voz.ocupado) void voz.iniciar();
            }}
          >
            {contexto.tipo === "CONEXAO" ? VOZ.ligar : VOZ.entrar}
          </button>
        </div>
      )}

      {visao !== null && visao.estado === "TOCANDO" && (
        <div className="flex flex-wrap items-center gap-(--e-3)">
          <p role="status" className={DICA}>
            {visao.educado ? VOZ.chamadaDe(apelidoDoOutro) : VOZ.chamando(apelidoDoOutro)}
          </p>
          {visao.educado && (
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-disabled={voz.ocupado || undefined}
              onClick={() => {
                if (!voz.ocupado) void voz.aceitar();
              }}
            >
              {VOZ.aceitar}
            </button>
          )}
          <button
            type="button"
            className={BOTAO_PERIGO}
            aria-disabled={voz.ocupado || undefined}
            onClick={() => {
              if (!voz.ocupado) {
                void (visao.educado ? voz.recusar() : voz.encerrar());
              }
            }}
          >
            {visao.educado ? VOZ.recusar : VOZ.cancelar}
          </button>
        </div>
      )}

      {visao !== null && visao.estado === "ATIVA" && visao.participacao === "OUTRO_APARELHO" && (
        <div className="flex flex-wrap items-center gap-(--e-3)">
          <p role="status" className={DICA}>
            {VOZ.outroAparelho}
          </p>
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={voz.ocupado || undefined}
            onClick={() => {
              if (!voz.ocupado) void voz.retomarAqui();
            }}
          >
            {VOZ.retomarAqui}
          </button>
        </div>
      )}

      {participando && (
        <>
          <div className="flex flex-wrap items-center gap-(--e-3)">
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-pressed={voz.meuMicrofoneLigado}
              aria-disabled={microfoneInativo || undefined}
              onClick={() => {
                if (microfoneInativo) return;
                void (voz.meuMicrofoneLigado ? voz.desligarMicrofone() : voz.ligarMicrofone());
              }}
            >
              {voz.meuMicrofoneLigado ? VOZ.desligarMicrofone : VOZ.ligarMicrofone}
            </button>

            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-pressed={voz.outroSilenciado}
              onClick={voz.alternarSilenciarOutro}
            >
              {voz.outroSilenciado ? VOZ.ouvir(apelidoDoOutro) : VOZ.silenciar(apelidoDoOutro)}
            </button>

            {(voz.reproducaoBloqueada || voz.audioSuspenso) && (
              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                onClick={() => {
                  void voz.ouvirAudio();
                }}
              >
                {VOZ.ouvirAudio}
              </button>
            )}

            <button
              type="button"
              className={BOTAO_PERIGO}
              onClick={() => {
                void voz.encerrar();
              }}
            >
              {VOZ.encerrar}
            </button>
          </div>

          <p className={DICA}>{voz.meuMicrofoneLigado ? VOZ.microfoneLigado : VOZ.microfoneDesligado}</p>
        </>
      )}

      <AvisoDoClipe />

      {voz.aviso !== null && !voltou && (
        <p role="status" aria-live="polite" className={DICA}>
          {voz.aviso}
        </p>
      )}

      {voz.erro !== null && !semVoz && (
        <p role="status" aria-live="polite" className="m-0 text-[0.875rem] text-coral">
          {voz.erro}
        </p>
      )}
    </section>
  );
}

function PainelDeVozAutonomo({
  contexto,
  apelidoDoOutro,
  canalEventos,
}: {
  contexto: ContextoDeVoz;
  apelidoDoOutro: string;
  canalEventos?: Canal;
}): ReactElement {
  const voz = useChamadaDeVoz(contexto, { canalEventos });
  return <PainelDeVozComEstado contexto={contexto} apelidoDoOutro={apelidoDoOutro} voz={voz} />;
}

export function PainelDeVoz({ contexto, apelidoDoOutro, canalEventos, chamada }: PropsPainelDeVoz): ReactElement {
  if (chamada !== undefined) {
    return <PainelDeVozComEstado contexto={contexto} apelidoDoOutro={apelidoDoOutro} voz={chamada} />;
  }
  return <PainelDeVozAutonomo contexto={contexto} apelidoDoOutro={apelidoDoOutro} canalEventos={canalEventos} />;
}
