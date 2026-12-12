import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { BOTAO_PRIMARIO, BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../componentes/estilos";
import type { Canal } from "../eventos/canal";
import { useProximoPasso, useResumoDaConexaoEmCache } from "./useConversa";
import { LembreteGentil } from "./LembreteGentil";
import { guardarRecusaDaSugestao, lerRecusaDaSugestao } from "./recusaDaSugestao";
import { nomeDoCenario } from "../telas/encontrar/textos";
import { PROXIMO_PASSO as TEXTOS } from "./textos";

/** A recusa persiste apenas referências e prazo; conteúdo privado permanece no cache da sessão. */
export function ProximoPassoCartao({
  id,
  eventos,
  convidar,
  ocupado,
  aoFechar,
}: {
  id: string;
  eventos: Canal;
  convidar: (cenario: string) => Promise<boolean>;
  ocupado: boolean;
  aoFechar: () => void;
}): ReactElement | null {
  const cliente = useQueryClient();
  const consulta = useProximoPasso(id, eventos);
  const resumo = useResumoDaConexaoEmCache(id);
  const cenario = consulta.data?.cenarioSugerido;
  const [agora, definirAgora] = useState(() => Date.now());
  const prazo = useQuery({
    queryKey: ["conexoes", id, "sugestao-adiada", cenario],
    queryFn: () => 0,
    initialData: () => (cenario === undefined || cenario === null ? 0 : lerRecusaDaSugestao(id, cenario, agora)),
    enabled: false,
    gcTime: Infinity,
  });
  const [erro, definirErro] = useState<string | null>(null);
  const [enviada, definirEnviada] = useState(false);
  const ativa = useRef(true);
  const enviando = useRef(false);
  useEffect(() => {
    ativa.current = true;
    return () => {
      ativa.current = false;
    };
  }, []);
  useEffect(() => {
    const restante = prazo.data - Date.now();
    if (restante <= 0) return;
    const temporizador = setTimeout(() => {
      definirAgora(Date.now());
    }, restante);
    return () => {
      clearTimeout(temporizador);
    };
  }, [prazo.data]);
  const lembrete = (
    <LembreteGentil
      lembrete={resumo === undefined ? (consulta.data?.lembrete ?? null) : resumo.lembrete}
      apelido={resumo?.apelido}
      ultimaMensagemEm={resumo?.ultimaMensagemEm}
      agora={agora}
    />
  );
  if (cenario === undefined || cenario === null || enviada || prazo.data > agora) return lembrete;
  async function enviar() {
    if (cenario === undefined || cenario === null || enviando.current || ocupado) return;
    enviando.current = true;
    definirErro(null);
    try {
      if ((await convidar(cenario)) && ativa.current) {
        definirEnviada(true);
        aoFechar();
      }
    } catch {
      if (ativa.current) definirErro(TEXTOS.falha);
    } finally {
      enviando.current = false;
    }
  }
  return (
    <>
      {lembrete}
      <div className="mt-(--e-5) grid gap-(--e-3) p-(--e-4) rounded-(--raio) border border-ceu-600">
        <p className={DICA}>{TEXTOS.sugestao(nomeDoCenario(cenario, cenario))}</p>
        <div className="flex flex-wrap gap-(--e-3)">
          <button
            type="button"
            className={BOTAO_PRIMARIO}
            aria-disabled={ocupado || undefined}
            onClick={() => {
              void enviar();
            }}
          >
            {TEXTOS.convidar}
          </button>
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={ocupado || undefined}
            onClick={() => {
              if (!ocupado) {
                cliente.setQueryData(
                  ["conexoes", id, "sugestao-adiada", cenario],
                  guardarRecusaDaSugestao(id, cenario, Date.now()),
                );
                aoFechar();
              }
            }}
          >
            {TEXTOS.agoraNao}
          </button>
        </div>
        {erro !== null && (
          <p role="alert" className={DICA}>
            {erro}
          </p>
        )}
      </div>
    </>
  );
}
