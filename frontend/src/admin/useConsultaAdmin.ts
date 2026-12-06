import { useCallback, useEffect, useState } from "react";

export interface EstadoConsultaAdmin<T> {
  dados: T | null;
  carregando: boolean;
  erro: unknown;
  agoraMs: number;
  recarregar: () => void;
  atualizarDados: (proximo: T | ((atual: T | null) => T | null)) => void;
}

/**
 * Executa consultas administrativas com cancelamento ao desmontar e sem chamar setState de forma
 * síncrona dentro de efeitos.
 */
export function useConsultaAdmin<T>(buscar: () => Promise<T>): EstadoConsultaAdmin<T> {
  const [dados, definirDados] = useState<T | null>(null);
  const [carregando, definirCarregando] = useState(true);
  const [erro, definirErro] = useState<unknown>(null);
  const [agoraMs, definirAgoraMs] = useState(() => Date.now());
  const [gatilho, definirGatilho] = useState(0);

  useEffect(() => {
    let ativo = true;
    buscar().then(
      (resultado) => {
        if (!ativo) {
          return;
        }
        definirDados(resultado);
        definirErro(null);
        definirAgoraMs(Date.now());
        definirCarregando(false);
      },
      (causa: unknown) => {
        if (!ativo) {
          return;
        }
        definirErro(causa);
        definirCarregando(false);
      },
    );
    return () => {
      ativo = false;
    };
  }, [buscar, gatilho]);

  const recarregar = useCallback(() => {
    definirCarregando(true);
    definirErro(null);
    definirGatilho((atual) => atual + 1);
  }, []);

  const atualizarDados = useCallback((proximo: T | ((atual: T | null) => T | null)) => {
    definirDados(proximo);
  }, []);

  return { dados, carregando, erro, agoraMs, recarregar, atualizarDados };
}
