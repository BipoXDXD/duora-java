// Raiz da composição: recebe o cenário já carregado, cria a sessão, o aviso e o som uma vez, liga a
// sessão aos componentes e guarda os efeitos que o main.js antigo fazia ao iniciar (céu pintado, Esc, som).

import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { api, apiDoEncontro } from "./api/cliente";
import { ladoDoEvento } from "./cena/efeitos";
import { criarSom, type Som } from "./cena/som";
import { carregarCenario as carregarCenarioPadrao } from "./cenario/carregar";
import { ProvedorDeCenario } from "./cenario/contexto";
import type { CenarioFront } from "./cenario/tipos";
import { useTrocaDeCenario } from "./cenario/trocarCenario";
import { Cena, type CenaRef } from "./componentes/Cena";
import { Moldura } from "./componentes/Moldura";
import { Painel } from "./componentes/Painel";
import { Topo } from "./componentes/Topo";
import { lerConvite } from "./convite";
import { type Aviso, criarAviso } from "./sessao/aviso";
import { criarSessao, type EstadoDaSessao, type Sessao } from "./sessao/sessao";
import { useAlturaDoParEAviso } from "./useAlturaDoParEAviso";
import { useFocoDaTelaCheia } from "./useFocoDaTelaCheia";
import { marcasDaCena, useSessao, visaoDaCena, visaoDaTela } from "./useSessao";
import { useSomDaRevelacao } from "./useSomDaRevelacao";
import { useTelaCheia } from "./useTelaCheia";

interface AvisoAdiado extends Aviso {
  /** Liga o aviso ao #aviso; antes disso não há onde anunciar (e a sessão ainda não começou). */
  ligar: (el: HTMLElement) => void;
}

/** A sessão nasce no primeiro render, quando o #aviso ainda não existe: ela recebe este adaptador. */
function criarAvisoAdiado(): AvisoAdiado {
  let real: Aviso | null = null;
  return {
    ligar(el) {
      real = criarAviso(el);
    },
    avisar(texto, tipo) {
      real?.avisar(texto, tipo);
    },
    avisarComDetalhe(fixo, variavel, tipo) {
      real?.avisarComDetalhe(fixo, variavel, tipo);
    },
  };
}

/** A sessão consulta a sala enquanto o app está montado; parar() também atende a remontagem do StrictMode. */
function useSessaoIniciada(sessao: Sessao): void {
  useEffect(() => {
    sessao.iniciar();
    return () => {
      sessao.parar();
    };
  }, [sessao]);
}

/** Um #convite= aberto nesta aba depois da carga (colado na barra, link na mesma aba) vai à sessão. */
function useConviteNaMesmaAba(sessao: Sessao, habilitado: boolean): void {
  useEffect(() => {
    if (!habilitado) return;
    const aoMudarHash = () => {
      const convite = lerConvite(location, history);
      if (convite !== null) {
        void sessao.receberConvite(convite);
      }
    };
    window.addEventListener("hashchange", aoMudarHash);
    return () => {
      window.removeEventListener("hashchange", aoMudarHash);
    };
  }, [sessao, habilitado]);
}

/**
 * O som desliga junto com o estado (a sessão terminou e o botão sumiu); ligar fica no clique, que é
 * onde o navegador deixa criar o áudio. O primeiro toque ou tecla em qualquer lugar já destrava o
 * áudio, para as notas do rádio tocarem quando a noite chega pelo polling, sem gesto. O acorde e as
 * notas só tocam na passagem para a noite vista ao vivo, não ao recarregar já revelado.
 */
function useSomDaSessao(som: Som, cenario: CenarioFront, estado: EstadoDaSessao): void {
  const { somLigado } = estado;
  useEffect(() => {
    if (!somLigado) {
      som.definir(false);
    }
  }, [som, somLigado]);

  useEffect(() => {
    const destravar = () => {
      som.desbloquear();
      document.removeEventListener("pointerdown", destravar);
      document.removeEventListener("keydown", destravar);
    };
    document.addEventListener("pointerdown", destravar);
    document.addEventListener("keydown", destravar);
    return () => {
      document.removeEventListener("pointerdown", destravar);
      document.removeEventListener("keydown", destravar);
    };
  }, [som]);

  useSomDaRevelacao(som, cenario, estado);
}

/** Esc em qualquer lugar desfaz a seleção da peça (o Topo segura o Esc da confirmação de saída). */
function useEscCancelaSelecao(sessao: Sessao): void {
  useEffect(() => {
    const aoTeclar = (evento: KeyboardEvent) => {
      if (evento.key === "Escape") {
        sessao.cancelarSelecao();
      }
    };
    document.addEventListener("keydown", aoTeclar);
    return () => {
      document.removeEventListener("keydown", aoTeclar);
    };
  }, [sessao]);
}

export function App({
  convite,
  cenario,
  acesso = "legado",
  carregarCenario = carregarCenarioPadrao,
}: {
  convite: string | null;
  cenario: CenarioFront;
  acesso?: "legado" | "conta";
  carregarCenario?: (id: string) => Promise<CenarioFront>;
}) {
  const refAviso = useRef<HTMLParagraphElement>(null);
  const refCena = useRef<CenaRef>(null);
  const [aviso] = useState(criarAvisoAdiado);
  const [sessao] = useState(() =>
    criarSessao({
      api: acesso === "conta" ? apiDoEncontro : api,
      aviso,
      convite: acesso === "conta" ? null : convite,
      cenario,
      acesso,
    }),
  );
  const [som] = useState(() => criarSom(cenario));

  useLayoutEffect(() => {
    if (refAviso.current !== null) {
      aviso.ligar(refAviso.current);
    }
  }, [aviso]);

  const estado = useSessao(sessao, refCena);
  useSessaoIniciada(sessao);
  useConviteNaMesmaAba(sessao, acesso === "legado");

  const visaoBruta = visaoDaTela(estado);
  const { cenarioAtual, aguardandoTroca } = useTrocaDeCenario(cenario, visaoBruta?.cenario, carregarCenario, (novo) => {
    sessao.definirCenario?.(novo);
    som.definirCenario?.(novo);
  });

  const [cenarioMotorPronto, setCenarioMotorPronto] = useState<string | null>(null);
  const ceuPintado = cenarioMotorPronto === cenarioAtual.id;
  useSomDaSessao(som, cenarioAtual, estado);
  useEscCancelaSelecao(sessao);
  const telaCheia = useTelaCheia(estado);
  useFocoDaTelaCheia(telaCheia.telaCheia);
  useAlturaDoParEAviso();

  const visao = aguardandoTroca ? null : visaoBruta;
  const visaoDaCenaAtual = aguardandoTroca ? null : visaoDaCena(estado);
  const estadoPainel: EstadoDaSessao = aguardandoTroca
    ? {
        tela: "carregando",
        enviando: estado.enviando,
        cenaVazia: true,
        confirmandoSaida: estado.confirmandoSaida,
        somLigado: estado.somLigado,
        momento: estado.momento,
        ladoTelescopio: null,
      }
    : estado;

  return (
    <ProvedorDeCenario value={cenarioAtual}>
      <Moldura
        momento={estadoPainel.momento}
        confirmandoSaida={estadoPainel.confirmandoSaida}
        ceuPintado={ceuPintado}
        telaCheia={telaCheia.telaCheia}
      >
        <Topo
          mostrarSair={acesso === "legado" && visao !== null}
          mostrarLinkDaConta={acesso === "legado" && estadoPainel.tela !== "carregando"}
          nomeParceiro={visao?.parceiro?.nome ?? null}
          confirmando={acesso === "legado" && estadoPainel.confirmandoSaida}
          enviandoSaida={estadoPainel.enviando === "sair"}
          aoAlternarSaida={estadoPainel.confirmandoSaida ? sessao.fecharSaida : sessao.abrirSaida}
          aoContinuar={sessao.fecharSaida}
          aoEncerrar={() => void sessao.encerrar()}
        />
        <Cena
          ref={refCena}
          visao={visaoDaCenaAtual}
          marcas={marcasDaCena(estadoPainel)}
          enviando={estadoPainel.enviando !== null}
          momento={estadoPainel.momento}
          ladoMeteoros={ladoDoEvento(cenarioAtual, visaoDaCenaAtual?.pecas ?? [], estadoPainel.ladoTelescopio)}
          cenario={cenarioAtual}
          aoEscolherPeca={(peca, minha) => void sessao.escolherPeca(peca, minha)}
          aoEscolherLugar={(lugar, bloqueio) => void sessao.escolherLugar(lugar, bloqueio)}
          aoTocarAbertura={() => void sessao.tocarAbertura()}
          aoMeteoro={() => {
            som.evento();
          }}
          aoFicarPronta={() => {
            setCenarioMotorPronto(cenarioAtual.id);
          }}
        />
        <Painel
          acesso={acesso}
          estado={estadoPainel}
          refAviso={refAviso}
          acoes={sessao}
          aoAvisar={aviso.avisar}
          aoCopiarConvite={(texto) => {
            aviso.avisar(texto);
          }}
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
