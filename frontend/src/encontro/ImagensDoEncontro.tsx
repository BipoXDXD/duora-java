import { type ChangeEvent, type ReactElement, useRef, useState } from "react";
import {
  type ConsentimentoImagens,
  consentirImagens,
  enviarImagemDoEncontro,
  type MensagemDoEncontro,
} from "../api/chat";
import { ErroHttp } from "../api/http";
import { BOTAO_SECUNDARIO_SEM_MARGEM, DICA, ERRO_DE_CAMPO, seDisponivel } from "../componentes/estilos";
import type { VisaoImagens } from "../dominio/visao";
import { AvisoDeImagens } from "./AvisoDeImagens";

export interface PropsImagensDoEncontro {
  imagens: VisaoImagens;
  aoAtualizarConsentimento?: (novo: ConsentimentoImagens) => void;
  aoEnviarImagem?: (mensagem: MensagemDoEncontro) => void;
}

/** Controles de consentimento mútuo e envio de imagens no encontro em andamento. */
export function ImagensDoEncontro({
  imagens,
  aoAtualizarConsentimento,
  aoEnviarImagem,
}: PropsImagensDoEncontro): ReactElement {
  const [avisoAberto, definirAvisoAberto] = useState(false);
  const [alterando, definirAlterando] = useState(false);
  const [enviando, definirEnviando] = useState(false);
  const [erro, definirErro] = useState<string | null>(null);
  const entradaRef = useRef<HTMLInputElement>(null);

  async function definirConsentimento(aceito: boolean) {
    if (alterando) {
      return;
    }
    definirAlterando(true);
    definirErro(null);
    try {
      const novo = await consentirImagens(aceito);
      definirAvisoAberto(false);
      aoAtualizarConsentimento?.(novo);
    } catch (falha: unknown) {
      if (falha instanceof ErroHttp) {
        definirErro(falha.mensagem ?? "Não foi possível atualizar a permissão de imagens.");
      } else {
        definirErro("Não foi possível atualizar a permissão de imagens.");
      }
    } finally {
      definirAlterando(false);
    }
  }

  async function aoEscolherArquivo(evento: ChangeEvent<HTMLInputElement>) {
    const arquivo = evento.target.files?.[0];
    evento.target.value = "";
    if (arquivo === undefined || enviando) {
      return;
    }
    definirEnviando(true);
    definirErro(null);
    try {
      const criada = await enviarImagemDoEncontro(arquivo);
      aoEnviarImagem?.(criada);
    } catch (falha: unknown) {
      if (falha instanceof ErroHttp) {
        definirErro(falha.mensagem ?? "Não foi possível enviar a imagem.");
      } else {
        definirErro("Não foi possível enviar a imagem.");
      }
    } finally {
      definirEnviando(false);
    }
  }

  return (
    <div className="grid gap-(--e-2)">
      <div className="flex flex-wrap items-center gap-(--e-3)">
        {!imagens.voce && (
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={alterando ? true : undefined}
            onClick={seDisponivel(alterando, () => {
              definirAvisoAberto(true);
            })}
          >
            Permitir imagens
          </button>
        )}
        {imagens.voce && !imagens.habilitadas && (
          <p className={DICA}>Você permitiu imagens. Esperando a outra pessoa aceitar.</p>
        )}
        {imagens.voce && (
          <button
            type="button"
            className={BOTAO_SECUNDARIO_SEM_MARGEM}
            aria-disabled={alterando ? true : undefined}
            onClick={seDisponivel(alterando, () => {
              void definirConsentimento(false);
            })}
          >
            Desligar imagens
          </button>
        )}
        {imagens.habilitadas && (
          <>
            <input
              ref={entradaRef}
              type="file"
              accept="image/jpeg,image/png,image/webp"
              aria-label="Escolher imagem"
              className="sr-only"
              onChange={(evento) => {
                void aoEscolherArquivo(evento);
              }}
            />
            <button
              type="button"
              className={BOTAO_SECUNDARIO_SEM_MARGEM}
              aria-disabled={enviando ? true : undefined}
              onClick={() => {
                if (!enviando) {
                  entradaRef.current?.click();
                }
              }}
            >
              {enviando ? "Enviando imagem…" : "Enviar imagem"}
            </button>
          </>
        )}
      </div>
      <p role="alert" className={ERRO_DE_CAMPO}>
        {erro ?? ""}
      </p>
      <AvisoDeImagens
        aberto={avisoAberto}
        enviando={alterando}
        aoPermitir={() => {
          void definirConsentimento(true);
        }}
        aoFechar={() => {
          definirAvisoAberto(false);
        }}
      />
    </div>
  );
}
