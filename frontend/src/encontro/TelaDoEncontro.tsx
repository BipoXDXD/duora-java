import { type ReactElement, useEffect, useId, useMemo, useRef, useState } from "react";
import type { ApiDoCenario } from "../api/cliente";
import { prepararCeuPintado } from "../cena/ceu";
import { ladoDosMeteoros } from "../cena/meteoros";
import { criarSom } from "../cena/som";
import { ProvedorDeCenario } from "../cenario/contexto";
import type { CenarioFront } from "../cenario/tipos";
import { Cena } from "../componentes/Cena";
import { Moldura } from "../componentes/Moldura";
import { Painel } from "../componentes/Painel";
import { Topo } from "../componentes/Topo";
import { BOTAO_TEXTO } from "../componentes/estilos";
import { type ContextoDenuncia, type MotivoDenuncia } from "../api/moderacao";
import { canal, type Canal } from "../eventos/canal";
import { DenunciarDialogo } from "../moderacao/DenunciarDialogo";
import { PainelDeVoz } from "../voz/PainelDeVoz";
import { useChamadaDeVoz } from "../voz/useChamadaDeVoz";
import { marcasDaCena, visaoDaCena, visaoDaTela } from "../useSessao";
import { useAlturaDoParEAviso } from "../useAlturaDoParEAviso";
import { useFocoDaTelaCheia } from "../useFocoDaTelaCheia";
import { useSomDaRevelacao } from "../useSomDaRevelacao";
import { useTelaCheia } from "../useTelaCheia";
import { CabecalhoDoEncontro } from "./CabecalhoDoEncontro";
import { ChatDoEncontro } from "./ChatDoEncontro";
import { useEncontro } from "./useEncontro";

export interface PropsTelaDoEncontro {
  cenario: CenarioFront;
  api?: ApiDoCenario;
  canalEventos?: Canal;
  aoNavegar?: (caminho: string) => void;
}

/** Composição completa do encontro: cabeçalho de segurança, cenário interativo e conversa. */
export function TelaDoEncontro({ cenario, api, canalEventos = canal, aoNavegar }: PropsTelaDoEncontro): ReactElement {
  const { sessao, estado, refCena, refAviso, avisar, recarregar, navegar } = useEncontro({
    cenario,
    api,
    canalEventos,
    aoNavegar,
  });
  const [som] = useState(() => criarSom(cenario));
  const [ceuPintado, definirCeuPintado] = useState(false);
  const [motorPronto, definirMotorPronto] = useState(false);
  const [abaCelular, definirAbaCelular] = useState<"cenario" | "conversa">("cenario");
  const [naoLidas, definirNaoLidas] = useState(0);
  const [denunciaChat, definirDenunciaChat] = useState<{
    contexto: ContextoDenuncia;
    motivoInicial?: MotivoDenuncia;
  } | null>(null);
  const abaAtualRef = useRef<"cenario" | "conversa">("cenario");
  const painelCenarioId = useId();
  const painelConversaId = useId();

  useEffect(() => {
    abaAtualRef.current = abaCelular;
  }, [abaCelular]);

  useEffect(() => {
    let montado = true;
    void prepararCeuPintado(cenario).then((carregou) => {
      if (montado) {
        definirCeuPintado(carregou);
      }
    });
    return () => {
      montado = false;
    };
  }, [cenario]);

  useEffect(() => {
    if (!estado.somLigado) {
      som.definir(false);
    }
  }, [som, estado.somLigado]);

  useEffect(() => {
    const destravar = () => {
      som.desbloquear();
      document.removeEventListener("pointerdown", destravar);
      document.removeEventListener("keydown", destravar);
    };
    const aoEsc = (evento: KeyboardEvent) => {
      if (evento.key === "Escape") {
        sessao.cancelarSelecao();
      }
    };
    document.addEventListener("pointerdown", destravar);
    document.addEventListener("keydown", destravar);
    document.addEventListener("keydown", aoEsc);
    return () => {
      document.removeEventListener("pointerdown", destravar);
      document.removeEventListener("keydown", destravar);
      document.removeEventListener("keydown", aoEsc);
    };
  }, [som, sessao]);

  useSomDaRevelacao(som, cenario, estado);
  const telaCheia = useTelaCheia(estado);
  useFocoDaTelaCheia(telaCheia.telaCheia);
  useAlturaDoParEAviso();

  const visao = visaoDaTela(estado);
  const visaoDaCenaAtual = visaoDaCena(estado);
  const encontroId = visao?.encontro?.id ?? visao?.encontroId ?? null;
  const contextoVoz = useMemo(() => ({ tipo: "ENCONTRO" as const, id: encontroId ?? "" }), [encontroId]);
  const voz = useChamadaDeVoz(contextoVoz, { canalEventos });

  if (visao === null) {
    return (
      <ProvedorDeCenario value={cenario}>
        <Moldura
          momento={estado.momento}
          confirmandoSaida={estado.confirmandoSaida}
          ceuPintado={ceuPintado || motorPronto}
          telaCheia={telaCheia.telaCheia}
        >
          <Topo
            mostrarSair={false}
            mostrarLinkDaConta={estado.tela !== "carregando"}
            nomeParceiro={null}
            confirmando={false}
            enviandoSaida={estado.enviando === "sair"}
            aoAlternarSaida={sessao.abrirSaida}
            aoContinuar={sessao.fecharSaida}
            aoEncerrar={() => void sessao.encerrar()}
          />
          <Cena
            ref={refCena}
            visao={visaoDaCenaAtual}
            marcas={marcasDaCena(estado)}
            enviando={estado.enviando !== null}
            momento={estado.momento}
            ladoMeteoros={ladoDosMeteoros(cenario, visaoDaCenaAtual?.pecas ?? [], estado.ladoTelescopio)}
            cenario={cenario}
            aoEscolherPeca={(peca, minha) => void sessao.escolherPeca(peca, minha)}
            aoEscolherLugar={(lugar, bloqueio) => void sessao.escolherLugar(lugar, bloqueio)}
            aoTocarAbertura={() => void sessao.tocarAbertura()}
            aoMeteoro={() => {
              som.meteoro();
            }}
            aoFicarPronta={() => {
              definirMotorPronto(true);
            }}
          />
          <Painel
            acesso="conta"
            estado={estado}
            refAviso={refAviso}
            acoes={sessao}
            aoAvisar={avisar}
            aoCopiarConvite={avisar}
            aoAlternarSom={() => {
              sessao.alternarSom();
              som.definir(sessao.obter().somLigado);
            }}
            telaCheia={telaCheia}
          />
        </Moldura>
      </ProvedorDeCenario>
    );
  }

  return (
    <ProvedorDeCenario value={cenario}>
      <div className="min-h-dvh flex flex-col bg-noite-950 text-marfim">
        <CabecalhoDoEncontro
          visao={visao}
          enviandoSaida={estado.enviando === "sair"}
          clipe={voz.clipe ?? undefined}
          aoRegistrarDenuncia={voz.cortarLocalmente}
          aoSair={() => void sessao.encerrar()}
          aoDenunciar={() => {
            navegar("/encontrar?aviso=denuncia");
          }}
          aoBloquear={() => {
            navegar("/encontrar?aviso=bloqueio");
          }}
          aoAvisar={avisar}
        />

        {encontroId !== null && encontroId !== "" && (
          <div className="border-b border-ceu-600/40 bg-noite-900 px-(--e-5) py-(--e-2) celular:px-(--e-4)">
            <PainelDeVoz
              contexto={contextoVoz}
              apelidoDoOutro={visao.parceiro?.nome ?? "esta pessoa"}
              canalEventos={canalEventos}
              chamada={voz}
            />
          </div>
        )}

        <div
          className="hidden max-[640px]:flex items-center gap-(--e-3) border-b border-ceu-600/40 bg-noite-900 px-(--e-4) py-(--e-2)"
          role="tablist"
          aria-label="Seções do encontro"
        >
          <button
            type="button"
            role="tab"
            aria-selected={abaCelular === "cenario"}
            aria-controls={painelCenarioId}
            className={`${BOTAO_TEXTO} ${abaCelular === "cenario" ? "text-ambar font-semibold" : "text-texto-2"}`}
            onClick={() => {
              definirAbaCelular("cenario");
            }}
          >
            Cenário
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={abaCelular === "conversa"}
            aria-controls={painelConversaId}
            className={`${BOTAO_TEXTO} ${abaCelular === "conversa" ? "text-ambar font-semibold" : "text-texto-2"}`}
            onClick={() => {
              definirAbaCelular("conversa");
              definirNaoLidas(0);
            }}
          >
            {naoLidas > 0 ? `Conversa (${String(naoLidas)})` : "Conversa"}
          </button>
        </div>

        <div className="flex-1 grid grid-cols-[minmax(0,1fr)_24rem] max-[640px]:grid-cols-1">
          <div
            id={painelCenarioId}
            className={`min-w-0 [&>.app]:h-full [&>.app]:min-h-[500px] ${
              abaCelular === "cenario" ? "" : "max-[640px]:hidden"
            }`}
          >
            <Moldura
              momento={estado.momento}
              confirmandoSaida={estado.confirmandoSaida}
              ceuPintado={ceuPintado || motorPronto}
              telaCheia={telaCheia.telaCheia}
            >
              <Topo
                mostrarSair={false}
                mostrarLinkDaConta={false}
                nomeParceiro={visao.parceiro?.nome ?? null}
                confirmando={false}
                enviandoSaida={estado.enviando === "sair"}
                aoAlternarSaida={sessao.abrirSaida}
                aoContinuar={sessao.fecharSaida}
                aoEncerrar={() => void sessao.encerrar()}
              />
              <Cena
                ref={refCena}
                visao={visaoDaCenaAtual}
                marcas={marcasDaCena(estado)}
                enviando={estado.enviando !== null}
                momento={estado.momento}
                ladoMeteoros={ladoDosMeteoros(cenario, visaoDaCenaAtual?.pecas ?? [], estado.ladoTelescopio)}
                cenario={cenario}
                aoEscolherPeca={(peca, minha) => void sessao.escolherPeca(peca, minha)}
                aoEscolherLugar={(lugar, bloqueio) => void sessao.escolherLugar(lugar, bloqueio)}
                aoTocarAbertura={() => void sessao.tocarAbertura()}
                aoMeteoro={() => {
                  som.meteoro();
                }}
                aoFicarPronta={() => {
                  definirMotorPronto(true);
                }}
              />
              <Painel
                acesso="conta"
                mostrarCabecalho={false}
                estado={estado}
                refAviso={refAviso}
                acoes={sessao}
                aoAvisar={avisar}
                aoCopiarConvite={avisar}
                aoAlternarSom={() => {
                  sessao.alternarSom();
                  som.definir(sessao.obter().somLigado);
                }}
                telaCheia={telaCheia}
              />
            </Moldura>
          </div>

          <aside
            id={painelConversaId}
            aria-label="Conversa do encontro"
            className={`border-l border-ceu-600/40 bg-noite-900 p-(--e-4) min-w-0 max-[640px]:border-l-0 ${
              abaCelular === "conversa" ? "" : "max-[640px]:hidden"
            }`}
          >
            <ChatDoEncontro
              canalEventos={canalEventos}
              imagens={visao.imagens ?? null}
              aoAtualizarConsentimento={() => {
                recarregar();
              }}
              aoDenunciarImagem={(imagemId) => {
                definirDenunciaChat({ contexto: { tipo: "IMAGEM_ENCONTRO", id: imagemId } });
              }}
              aoDenunciarMensagem={(mensagemId) => {
                definirDenunciaChat({
                  contexto: { tipo: "MENSAGEM_ENCONTRO", id: mensagemId },
                  motivoInicial: "SPAM_OU_GOLPE",
                });
              }}
              aoReceberMensagem={(mensagem) => {
                if (!mensagem.minha && abaAtualRef.current !== "conversa") {
                  definirNaoLidas((atual) => atual + 1);
                }
              }}
            />
          </aside>
        </div>
      </div>

      <DenunciarDialogo
        aberto={denunciaChat !== null}
        contexto={denunciaChat?.contexto ?? { tipo: "IMAGEM_ENCONTRO", id: "imagem" }}
        motivoInicial={denunciaChat?.motivoInicial}
        aoConcluir={() => {
          navegar("/encontrar?aviso=denuncia");
        }}
        aoFechar={() => {
          definirDenunciaChat(null);
        }}
      />
    </ProvedorDeCenario>
  );
}
