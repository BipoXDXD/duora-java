// Metadado local da recusa: namespace opaco do login + conexão/cenário + expiração.
// Nunca grava mensagens, perfis, credenciais ou identificadores de mensagem.
export const PRAZO_DA_RECUSA = 7 * 86_400_000;
const PREFIXO = "duora.conexoes.sugestao.";
const SESSAO = `${PREFIXO}sessao`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const CENARIO = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

function namespace(): string | null {
  const valor = localStorage.getItem(SESSAO);
  return valor !== null && UUID.test(valor) ? valor : null;
}

function chave(login: string, conexao: string, cenario: string): string {
  return `${PREFIXO}${login}.${conexao}.${cenario}`;
}

/** Armazenamento inacessível ou adulterado nunca impede a conversa. */
export function lerRecusaDaSugestao(conexao: string, cenario: string, agora: number): number {
  if (!UUID.test(conexao) || !CENARIO.test(cenario)) return 0;
  try {
    const login = namespace();
    if (login === null) return 0;
    const bruto = localStorage.getItem(chave(login, conexao, cenario));
    if (bruto === null || !/^\d{13}$/.test(bruto)) return 0;
    const ate = Number(bruto);
    return Number.isSafeInteger(ate) && ate > agora && ate <= agora + PRAZO_DA_RECUSA ? ate : 0;
  } catch {
    return 0;
  }
}

export function guardarRecusaDaSugestao(conexao: string, cenario: string, agora: number): number {
  const ate = agora + PRAZO_DA_RECUSA;
  if (!UUID.test(conexao) || !CENARIO.test(cenario)) return ate;
  try {
    let login = namespace();
    if (login === null) {
      login = crypto.randomUUID();
      localStorage.setItem(SESSAO, login);
    }
    localStorage.setItem(chave(login, conexao, cenario), String(ate));
  } catch {
    /* A tela mantém a recusa em RAM até poder persistir. */
  }
  return ate;
}

/** Logout/novo login rotaciona o namespace; revogação remove só o vínculo indicado. */
export function limparRecusasDasSugestoes(conexao?: string): void {
  try {
    const login = namespace();
    if (login !== null) {
      const inicio = `${PREFIXO}${login}.${conexao === undefined ? "" : `${conexao}.`}`;
      const chaves: string[] = [];
      for (let i = 0; i < localStorage.length; i += 1) {
        const item = localStorage.key(i);
        if (item?.startsWith(inicio)) chaves.push(item);
      }
      for (const item of chaves) localStorage.removeItem(item);
    }
    if (conexao === undefined) localStorage.removeItem(SESSAO);
  } catch {
    /* Não há dados privados no armazenamento; o cache da sessão é sempre limpo. */
  }
}
