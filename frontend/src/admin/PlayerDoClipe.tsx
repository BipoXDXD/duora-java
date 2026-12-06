import type { ReactElement } from "react";
import { urlClipeDenuncia } from "./api";
import { formatarDuracaoAudio } from "./formatacao";

export function PlayerDoClipe({ denunciaId, duracaoMs }: { denunciaId: string; duracaoMs: number }): ReactElement {
  return (
    <section
      aria-label="Clipe de áudio da denúncia"
      className="p-(--e-4) rounded-(--raio) border border-ceu-600 bg-noite-950 grid gap-(--e-2)"
    >
      <p className="m-0 text-[0.875rem] font-semibold text-marfim">Evidência de áudio</p>
      <p className="m-0 text-[0.875rem] text-texto-2">{formatarDuracaoAudio(duracaoMs)}</p>
      <audio controls preload="none" src={urlClipeDenuncia(denunciaId)} className="w-full" />
    </section>
  );
}
