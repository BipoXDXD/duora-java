export type TipoDeContextoVoz = "ENCONTRO" | "CONEXAO";

export interface ContextoDeVoz {
  tipo: TipoDeContextoVoz;
  id: string;
}

export type EstadoDaChamada = "TOCANDO" | "ATIVA" | "ENCERRADA" | "RECUSADA" | "EXPIRADA";

export type Participacao = "PROPRIA" | "OUTRO_APARELHO" | "AINDA_NAO_ENTROU";

export interface VisaoDaChamada {
  chamadaId: string;
  contexto: ContextoDeVoz;
  estado: EstadoDaChamada;
  educado: boolean;
  versao: number;
  negociacao: number;
  toqueAte: string | null;
  participacao: Participacao;
  meuMicrofone: boolean;
  microfoneDoOutro: boolean;
}

export interface DescricaoSinalDeVoz {
  type: "offer" | "answer";
  sdp: string;
}

export type SinalDeVoz =
  { descricao: DescricaoSinalDeVoz; candidato?: never } | { candidato: RTCIceCandidateInit | null; descricao?: never };

export type SinalRecebido = SinalDeVoz & {
  chamadaId: string;
  negociacao: number;
};

export interface ReferenciaDaChamada {
  chamadaId: string;
  versao: number;
}

export interface ServidorIce {
  urls: string[];
  username: string;
  credential: string;
}

export interface CredenciaisTurn {
  iceServers: ServidorIce[];
  ttlSegundos: number;
  somenteRelay: boolean;
}

export type AcaoDaChamada = "aceitar" | "recusar" | "encerrar" | "batimento";

export type EstadoConexaoWebRtc = RTCPeerConnectionState;

export interface OpcoesConexaoDeVoz {
  enviarSinal?: (sinal: SinalDeVoz) => Promise<void>;
  obterCredenciais?: () => Promise<CredenciaisTurn>;
  aoMudarAudioRemoto?: (fluxo: MediaStream) => void;
  aoBloquearReproducao?: (bloqueado: boolean) => void;
  aoMudarEstadoConexao?: (estado: EstadoConexaoWebRtc) => void;
  aoFalhar?: (erro: unknown) => void;
  aoOuvir?: () => Promise<void>;
  criarPeerConnection?: (config: RTCConfiguration) => RTCPeerConnection;
  pedirMicrofone?: () => Promise<MediaStream>;
  criarElementoAudio?: () => HTMLAudioElement;
}

export interface ConexaoDeVoz {
  readonly fluxoRemoto: MediaStream;
  ligarMicrofone(): Promise<void>;
  desligarMicrofone(): Promise<void>;
  ouvir(): Promise<void>;
  receberSinal(sinal: SinalDeVoz): Promise<void>;
  silenciarOutro(silenciado: boolean): void;
  fechar(): void;
}
