// Som opcional: ambiente em loop baixo, um acorde quando o céu escurece e um toque a cada
// meteoro. Usa Web Audio (o loop de <audio> com MP3 deixa um silêncio a cada volta). Só
// baixa os arquivos quando a pessoa liga o som e falha em silêncio. Nada depende dele.
// Exceção: as notas do rádio tocam mesmo com o som desligado (o chamador decide quando); depois
// delas, com o som ainda desligado, o contexto volta a ficar suspenso. O mesmo vale para o
// destravar do primeiro gesto: o contexto fica destravado, mas não roda em silêncio.

import type { CenarioFront, SomDoCenario } from "../cenario/tipos";

type ChaveSom = "ambiente" | "evento" | "revelacao";
const NOMES: readonly ChaveSom[] = ["ambiente", "evento", "revelacao"];
const SUBIDA_S = 1.5;

/** URL e volume de cada som, como o cenário define (mantendo `meteoro` como alias de `evento`). */
export function arquivosDoSom(c: CenarioFront): Record<ChaveSom | "meteoro", SomDoCenario> {
  const ev = c.eventoSonoro();
  const evento = { url: ev.url, volume: ev.volume };
  return {
    ambiente: c.som("ambiente"),
    evento,
    meteoro: evento,
    revelacao: c.som("revelacao"),
  };
}

/** O Safari antigo só expõe o construtor com prefixo. */
type JanelaComAudio = Window & { webkitAudioContext?: typeof AudioContext };

export interface Som {
  definir(ligado: boolean): void;
  definirCenario?(c: CenarioFront): void;
  evento(): void;
  meteoro(): void;
  revelacao(): void;
  /** Toca uma vez o som da URL, mesmo com o som desligado; falha em silêncio. Com o som desligado, suspende o contexto ao terminar. */
  notas(url: string, volume: number): void;
  /** Cria e retoma o contexto (dentro de um gesto), sem baixar nada; com o som desligado, suspende de novo em seguida. */
  desbloquear(): void;
}

async function carregar(contexto: AudioContext, url: string): Promise<AudioBuffer | null> {
  try {
    const resposta = await fetch(url);
    if (!resposta.ok) {
      return null;
    }
    return await contexto.decodeAudioData(await resposta.arrayBuffer());
  } catch {
    return null;
  }
}

export function criarSom(c: CenarioFront): Som {
  let cenarioAtualId = c.id;
  let arquivos = arquivosDoSom(c);
  let ligado = false;
  let contexto: AudioContext | null = null;
  let carregamento: Promise<void> | null = null;
  const buffers: Partial<Record<ChaveSom, AudioBuffer | null>> = {};
  let ambiente: AudioBufferSourceNode | null = null;
  let ganhoAmbiente: GainNode | null = null;
  /** Notas em andamento (baixando ou tocando): enquanto houver alguma, o contexto não suspende. */
  let notasEmAndamento = 0;

  /** Cria o contexto na primeira vez; null se o navegador não tem Web Audio. */
  function obterContexto(): AudioContext | null {
    if (!contexto) {
      const janela: JanelaComAudio = window;
      // O tipo do DOM diz que AudioContext sempre existe; navegadores antigos discordam.
      // eslint-disable-next-line @typescript-eslint/no-unnecessary-condition
      const Contexto = window.AudioContext ?? janela.webkitAudioContext;
      // eslint-disable-next-line @typescript-eslint/no-unnecessary-condition
      if (!Contexto) {
        return null;
      }
      contexto = new Contexto();
    }
    return contexto;
  }

  /** Cria o contexto na primeira vez e o retoma; null se o navegador não tem Web Audio. */
  function desbloquear(): AudioContext | null {
    const meu = obterContexto();
    meu?.resume().catch(() => {});
    return meu;
  }

  function preparar(meu: AudioContext): Promise<void> {
    carregamento ??= Promise.all(
      NOMES.map(async (nome) => {
        buffers[nome] = await carregar(meu, arquivos[nome].url);
      }),
    ).then(() => {
      // Nada carregou (rede, servidor fora): esquece para tentar de novo no próximo clique.
      if (Object.values(buffers).every((b) => !b)) {
        carregamento = null;
      }
    });
    return carregamento;
  }

  function tocar(meu: AudioContext, buffer: AudioBuffer, volume: number, aoTerminar = () => {}): void {
    const ganho = meu.createGain();
    ganho.gain.value = volume;
    ganho.connect(meu.destination);
    const fonte = meu.createBufferSource();
    fonte.buffer = buffer;
    fonte.connect(ganho);
    fonte.addEventListener("ended", () => {
      ganho.disconnect();
      aoTerminar();
    });
    fonte.start();
  }

  /** Som desligado e nenhuma nota em andamento: o contexto não fica rodando em silêncio. */
  function suspenderSeOcioso(meu: AudioContext): void {
    if (!ligado && notasEmAndamento === 0) {
      meu.suspend().catch(() => {});
    }
  }

  function iniciarAmbiente(): void {
    const buffer = buffers.ambiente;
    if (ambiente || !buffer || !contexto) {
      return;
    }
    ganhoAmbiente = contexto.createGain();
    ganhoAmbiente.gain.setValueAtTime(0, contexto.currentTime);
    ganhoAmbiente.gain.linearRampToValueAtTime(arquivos.ambiente.volume, contexto.currentTime + SUBIDA_S);
    ganhoAmbiente.connect(contexto.destination);
    ambiente = contexto.createBufferSource();
    ambiente.buffer = buffer;
    ambiente.loop = true;
    ambiente.connect(ganhoAmbiente);
    ambiente.start();
  }

  function pararAmbiente(): void {
    ambiente?.stop();
    ambiente?.disconnect();
    ganhoAmbiente?.disconnect();
    ambiente = null;
    ganhoAmbiente = null;
  }

  function disparar(nome: ChaveSom): void {
    if (!ligado || !contexto) {
      return;
    }
    const buffer = buffers[nome];
    if (!buffer) {
      // Ainda carregando: toca quando chegar, se o som continuar ligado.
      void carregamento?.then(() => {
        if (buffers[nome]) {
          disparar(nome);
        }
      });
      return;
    }
    tocar(contexto, buffer, arquivos[nome].volume);
  }

  return {
    definir(valor) {
      ligado = valor;
      if (!ligado) {
        pararAmbiente();
        contexto?.suspend().catch(() => {});
        return;
      }
      // Criado e retomado dentro do clique, como os navegadores exigem.
      const meu = desbloquear();
      if (!meu) {
        return;
      }
      void preparar(meu).then(() => {
        if (ligado) {
          iniciarAmbiente();
        }
      });
    },
    definirCenario(novo) {
      if (novo.id === cenarioAtualId) {
        return;
      }
      cenarioAtualId = novo.id;
      arquivos = arquivosDoSom(novo);
      carregamento = null;
      delete buffers.ambiente;
      delete buffers.evento;
      delete buffers.revelacao;
      if (ligado) {
        pararAmbiente();
        const meu = desbloquear();
        if (meu) {
          void preparar(meu).then(() => {
            if (ligado) {
              iniciarAmbiente();
            }
          });
        }
      }
    },
    evento() {
      disparar("evento");
    },
    meteoro() {
      disparar("evento");
    },
    revelacao() {
      disparar("revelacao");
    },
    notas(url, volume) {
      const meu = desbloquear();
      if (!meu) {
        return;
      }
      notasEmAndamento += 1;
      const terminar = () => {
        notasEmAndamento -= 1;
        suspenderSeOcioso(meu);
      };
      void carregar(meu, url)
        .then((buffer) => {
          if (buffer) {
            tocar(meu, buffer, volume, terminar);
          } else {
            terminar();
          }
        })
        // carregar já engole os erros da rede; aqui cai um tocar que lança (sem saída de áudio).
        .catch(terminar);
    },
    desbloquear() {
      const meu = obterContexto();
      // O resume dentro do gesto já destravou o áudio (as notas podem tocar depois, pelo polling).
      meu
        ?.resume()
        .then(() => {
          suspenderSeOcioso(meu);
        })
        .catch(() => {});
    },
  };
}
