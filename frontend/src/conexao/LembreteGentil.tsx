import type { ReactElement } from "react";
import type { ConexaoResumo } from "../api/conexoes";
import { DICA } from "../componentes/estilos";

const CONTINUACAO = "Quer continuar? Se não quiser, tudo bem: você pode desfazer a conexão.";

/** O backend decide a pendência. O instante serve apenas para apresentar o tempo decorrido. */
export function LembreteGentil({
  lembrete,
  apelido,
  ultimaMensagemEm,
  agora,
}: {
  lembrete: ConexaoResumo["lembrete"];
  apelido?: string;
  ultimaMensagemEm?: string | null;
  agora: number;
}): ReactElement | null {
  if (lembrete === null) return null;
  let texto = "Vocês se conectaram. Que tal dizer oi?";
  if (lembrete === "SUA_VEZ") {
    texto = CONTINUACAO;
    const em = ultimaMensagemEm === undefined || ultimaMensagemEm === null ? NaN : Date.parse(ultimaMensagemEm);
    if (apelido !== undefined && apelido.trim() !== "" && Number.isFinite(em) && em <= agora) {
      const dias = Math.floor((agora - em) / 86_400_000);
      texto = `${apelido} respondeu há ${String(dias)} ${dias === 1 ? "dia" : "dias"}. ${CONTINUACAO}`;
    }
  }
  return <p className={`${DICA} mt-(--e-5)`}>{texto}</p>;
}
