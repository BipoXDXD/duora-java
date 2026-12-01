import { useEffect, useRef, useState, type ReactElement } from "react";
import { BOTAO_SECUNDARIO_SEM_MARGEM, DICA } from "../../componentes/estilos";
import { ativarAvisos, type ResultadoDosAvisos } from "../../notificacao/avisos";
import { AVISOS } from "./textos";

export interface PropsDeAtivarAvisos {
  /** Chamado com true quando os avisos ficam ativos (no clique ou numa concessão posterior). */
  aoMudar: (ativos: boolean) => void;
}

/**
 * O botão que ativa os avisos no navegador. A permissão só é pedida no clique (nunca na montagem), e
 * o resultado fica numa região viva própria, sempre no layout para o leitor anunciar a troca.
 */
export function AtivarAvisos({ aoMudar }: PropsDeAtivarAvisos): ReactElement {
  const [ativando, setAtivando] = useState(false);
  const [resultado, setResultado] = useState<ResultadoDosAvisos | null>(null);
  // Trava síncrona contra o duplo toque: o estado só chega no render seguinte.
  const pedindo = useRef(false);
  const montado = useRef(false);
  // A concessão pode chegar depois que a tela já trocou o botão de lugar.
  const aoMudarAtual = useRef(aoMudar);
  useEffect(() => {
    aoMudarAtual.current = aoMudar;
  }, [aoMudar]);
  useEffect(() => {
    montado.current = true;
    return () => {
      montado.current = false;
    };
  }, []);

  function ativar() {
    if (pedindo.current) {
      return;
    }
    pedindo.current = true;
    setAtivando(true);
    setResultado(null);
    const aoAtivarDepois = () => {
      if (montado.current) {
        setResultado("ativado");
      }
      aoMudarAtual.current(true);
    };
    ativarAvisos(aoAtivarDepois).then(
      (r) => {
        pedindo.current = false;
        if (montado.current) {
          setAtivando(false);
          setResultado(r);
        }
        if (r === "ativado") {
          aoMudarAtual.current(true);
        }
      },
      () => {
        pedindo.current = false;
        if (montado.current) {
          setAtivando(false);
          setResultado("falhou");
        }
      },
    );
  }

  return (
    <div className="grid gap-(--e-2) justify-items-start">
      {resultado !== "desligado" && (
        <button
          type="button"
          className={BOTAO_SECUNDARIO_SEM_MARGEM}
          aria-disabled={ativando ? true : undefined}
          onClick={ativar}
        >
          {ativando ? AVISOS.ativando : AVISOS.ativar}
        </button>
      )}
      <div role="status" data-testid="resultado-dos-avisos" className="max-w-[46ch]">
        {resultado !== null && <p className={DICA}>{AVISOS.resultado[resultado]}</p>}
      </div>
    </div>
  );
}
