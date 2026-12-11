import type { ReactElement } from "react";
import { BOTAO_PERIGO, BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../componentes/estilos";
import type { Canal } from "../eventos/canal";
import { AvisoDoClipe } from "./clipe/AvisoDoClipe";
import { EstadoDaVoz } from "./EstadoDaVoz";
import type { ContextoDeVoz } from "./tipos";
import {
  type EstadoChamadaDeVoz,
  TEXTO_MIC_DESLIGADO,
  TEXTO_VOZ_INDISPONIVEL,
  TEXTO_VOZ_VOLTOU,
  useChamadaDeVoz,
} from "./useChamadaDeVoz";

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
  const voltou = voz.aviso === TEXTO_VOZ_VOLTOU;
  const microfoneInativo = situacao !== "conectada" && !voz.meuMicrofoneLigado;

  if (!voz.suportada) {
    return (
      <section aria-label="Voz" className="rounded-(--raio) border border-ceu-600/60 bg-noite-900 p-(--e-3)">
        <p role="status" className={DICA}>
          {TEXTO_VOZ_INDISPONIVEL}
        </p>
      </section>
    );
  }

  return (
    <section
      aria-label="Voz"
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
              Tentar de novo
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
            {contexto.tipo === "CONEXAO" ? "Ligar por voz" : "Entrar na voz"}
          </button>
        </div>
      )}

      {visao !== null && visao.estado === "TOCANDO" && (
        <div className="flex flex-wrap items-center gap-(--e-3)">
          <p role="status" className={DICA}>
            {visao.educado ? `Chamada de voz de ${apelidoDoOutro}.` : `Chamando ${apelidoDoOutro}…`}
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
              Aceitar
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
            {visao.educado ? "Recusar" : "Cancelar"}
          </button>
        </div>
      )}

      {visao !== null && visao.estado === "ATIVA" && visao.participacao === "OUTRO_APARELHO" && (
        <div className="flex flex-wrap items-center gap-(--e-3)">
          <p role="status" className={DICA}>
            A voz está ativa em outro aparelho ou aba.
          </p>
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={voz.ocupado || undefined}
            onClick={() => {
              if (!voz.ocupado) void voz.retomarAqui();
            }}
          >
            Retomar aqui
          </button>
          <button
            type="button"
            className={BOTAO_PERIGO}
            onClick={() => {
              void voz.encerrar();
            }}
          >
            Encerrar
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
              {voz.meuMicrofoneLigado ? "Desligar microfone" : "Ligar microfone"}
            </button>

            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-pressed={voz.outroSilenciado}
              onClick={voz.alternarSilenciarOutro}
            >
              {voz.outroSilenciado ? `Ouvir ${apelidoDoOutro}` : `Silenciar ${apelidoDoOutro}`}
            </button>

            {(voz.reproducaoBloqueada || voz.audioSuspenso) && (
              <button
                type="button"
                className={BOTAO_SECUNDARIO_SEM_MARGEM}
                onClick={() => {
                  void voz.ouvirAudio();
                }}
              >
                Ouvir áudio
              </button>
            )}

            <button
              type="button"
              className={BOTAO_PERIGO}
              onClick={() => {
                void voz.encerrar();
              }}
            >
              Encerrar
            </button>
          </div>

          <p className={DICA}>{voz.meuMicrofoneLigado ? "Seu microfone está ligado." : TEXTO_MIC_DESLIGADO}</p>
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
