// Textos fixos das telas de conta. As mensagens de negócio (sucesso, e-mail recusado) vêm do servidor.

import { emIdioma } from "../../idioma/idioma";

/** O link de volta ao "/", nas telas sem próximo passo na casca. */
const VOLTAR_AO_TERRACO = emIdioma({ pt: "Voltar ao terraço", en: "Back to the terrace" });

/** A verificação de segurança (Turnstile), nas telas que a pedem antes de enviar. */
export const VERIFICACAO = emIdioma({
  pt: {
    aguarde: "Aguarde a verificação de segurança acima.",
    falha: "Não conseguimos carregar a verificação de segurança.",
    tentarDeNovo: "Tentar de novo",
  },
  en: {
    aguarde: "Wait for the security check above.",
    falha: "We couldn't load the security check.",
    tentarDeNovo: "Try again",
  },
});

export const ENTRAR = emIdioma({
  pt: {
    titulo: "Entrar no Duora",
    tituloDaAba: "Entrar · Duora",
    rotuloDoEmail: "Seu e-mail",
    enviar: "Enviar link",
    enviando: "Enviando…",
    /** Falha sem resposta conclusiva (rede, servidor fora do ar, 409): o link pode ter saído. */
    falhaNoEnvio: "Não conseguimos confirmar o envio do link. Tente de novo em instantes.",
  },
  en: {
    titulo: "Sign in to Duora",
    tituloDaAba: "Sign in · Duora",
    rotuloDoEmail: "Your email",
    enviar: "Send link",
    enviando: "Sending…",
    falhaNoEnvio: "We couldn't confirm that the link was sent. Try again in a moment.",
  },
});

export const CONFIRMAR = emIdioma({
  pt: {
    titulo: "Confirmar entrada",
    tituloDaAba: "Confirmar entrada · Duora",
    /** O POST só sai no clique: um leitor de e-mail que pré-abre o link não gasta o token. */
    instrucao: "Use o botão Entrar para abrir sua sessão neste navegador.",
    entrar: "Entrar",
    entrando: "Entrando…",
    semToken: "Não encontramos o código do link. Abra o link do e-mail de novo ou peça um novo.",
    pedirNovoLink: "Pedir novo link",
    /** Reservas para quando o servidor não manda a mensagem dele (ele sempre manda). */
    linkInvalido: "Este link expirou ou já foi usado. Peça um novo.",
    contaIndisponivel: "Esta conta não está disponível.",
    /** Falha sem resposta conclusiva (rede, servidor fora do ar): o token pode não ter sido gasto. */
    falha: "Não conseguimos confirmar a entrada. Tente de novo em instantes.",
    /** A sessão abriu, mas a leitura da conta falhou: o token já foi gasto, então o caminho é o terraço. */
    falhaDepoisDaEntrada: "Sua entrada foi confirmada, mas a próxima página não carregou.",
    continuarNoTerraco: "Continuar no terraço",
  },
  en: {
    titulo: "Confirm sign-in",
    tituloDaAba: "Confirm sign-in · Duora",
    instrucao: "Select Sign in to continue in this browser.",
    entrar: "Sign in",
    entrando: "Signing in…",
    semToken: "We couldn't find the code in this link. Open the link from the email again or request a new one.",
    pedirNovoLink: "Request a new link",
    linkInvalido: "This link expired or was already used. Request a new one.",
    contaIndisponivel: "This account isn't available.",
    falha: "We couldn't confirm your sign-in. Try again in a moment.",
    falhaDepoisDaEntrada: "You're signed in, but the next page didn't load.",
    continuarNoTerraco: "Continue to the terrace",
  },
});

export const CADASTRO = emIdioma({
  pt: {
    titulo: "Falta pouco",
    /** No desfecho sem volta (menor de idade, conta indisponível). */
    tituloNaoConcluido: "Cadastro não concluído",
    tituloDaAba: "Cadastro · Duora",
    rotuloDaData: "Data de nascimento",
    ajudaDaData: "Não dá para mudar depois.",
    /** O parágrafo dos links; os nomes dos documentos viram links fora do rótulo da caixa. */
    leiaAntes: "Leia os",
    termos: "Termos de uso",
    e: "e a",
    privacidade: "Política de privacidade",
    novaAba: "(abre em nova aba)",
    rotuloDoAceite: "Li e aceito os Termos de uso e a Política de privacidade",
    concluir: "Concluir cadastro",
    concluindo: "Concluindo…",
    semData: "Informe sua data de nascimento.",
    semAceite: "Marque a caixa para aceitar os termos.",
    menorDeIdade: "O Duora é só para maiores de 18 anos. Não criamos a conta.",
    voltarAoTerraco: VOLTAR_AO_TERRACO,
    carregandoTermos: "Carregando os termos…",
    falhaDosTermos: "Não conseguimos carregar os termos. Tente de novo em instantes.",
    tentarDeNovo: "Tentar de novo",
    /** Reservas para quando o servidor não manda a mensagem dele (ele sempre manda). */
    dataInvalida: "Confira a data de nascimento.",
    termosDesatualizados: "Os termos mudaram. Leia a versão nova e marque a caixa de novo.",
    /** Falha sem resposta conclusiva (rede, servidor fora do ar). */
    falha: "Não conseguimos concluir o cadastro. Tente de novo em instantes.",
  },
  en: {
    titulo: "Almost there",
    tituloNaoConcluido: "Sign-up not finished",
    tituloDaAba: "Sign up · Duora",
    rotuloDaData: "Date of birth",
    ajudaDaData: "You can't change this later.",
    leiaAntes: "Read the",
    termos: "Terms of Use",
    e: "and the",
    privacidade: "Privacy Policy",
    novaAba: "(opens in a new tab)",
    rotuloDoAceite: "I've read and accept the Terms of Use and Privacy Policy",
    concluir: "Finish signing up",
    concluindo: "Finishing…",
    semData: "Enter your date of birth.",
    semAceite: "Check the box to accept the terms.",
    menorDeIdade: "Duora is only for people 18 and older. We didn't create the account.",
    voltarAoTerraco: VOLTAR_AO_TERRACO,
    carregandoTermos: "Loading the terms…",
    falhaDosTermos: "We couldn't load the terms. Try again in a moment.",
    tentarDeNovo: "Try again",
    dataInvalida: "Check your date of birth.",
    termosDesatualizados: "The terms have changed. Read the new version and check the box again.",
    falha: "We couldn't finish your sign-up. Try again in a moment.",
  },
});

export const MINHA_CONTA = emIdioma({
  pt: {
    titulo: "Minha conta",
    tituloDaAba: "Minha conta · Duora",
    /** Só com AGUARDANDO_VERIFICACAO, junto do link para a verificação. */
    faltaConfirmar: "Falta confirmar sua idade.",
    confirmarIdade: "Confirmar minha idade",
    /** Só com a verificação de idade aprovada. */
    selo: "Conta verificada",
    descricaoDoSelo: "Confirmamos que você tem 18 anos ou mais.",
    /** Só com a conta ATIVA: a entrada para a fila e o convite privado. */
    encontrar: "Encontrar alguém",
    /** Só com a conta ATIVA: a entrada para as telas de perfil. */
    tituloDoPerfil: "Seu perfil",
    meuPerfil: "Meu perfil",
    preferencias: "Preferências de encontro",
    /** Só com a conta ATIVA: os avisos no navegador quando alguém compatível está esperando. */
    tituloDosAvisos: "Avisos",
    avisosAtivos: "Você recebe um aviso quando alguém compatível está esperando.",
    avisosInativos: "Receba um aviso quando alguém compatível estiver esperando.",
    desativarAvisos: "Desativar avisos",
    sair: "Sair da conta",
    saindo: "Saindo…",
    /** Falha sem resposta conclusiva (rede, servidor fora do ar): a sessão pode seguir aberta. */
    falhaAoSair: "Não conseguimos encerrar a sessão. Tente de novo em instantes.",
    tituloDaExclusao: "Excluir conta",
    avisoDaExclusao: "Apaga seus dados pessoais. Não dá para desfazer.",
    excluir: "Excluir conta",
    excluindo: "Excluindo…",
    tituloDoDialogo: "Excluir sua conta?",
    textoDoDialogo: "Apagamos seus dados pessoais agora. Não dá para desfazer.",
    /**
     * Falha sem resposta conclusiva. Tentar de novo é seguro: se a exclusão chegou ao servidor, a nova
     * tentativa recebe 401 e a tela leva a /entrar.
     */
    falhaAoExcluir: "Não conseguimos excluir a conta. Tente de novo em instantes.",
    tituloExcluida: "Conta excluída",
    tituloDaAbaExcluida: "Conta excluída · Duora",
    voltarAoTerraco: VOLTAR_AO_TERRACO,
  },
  en: {
    titulo: "My account",
    tituloDaAba: "My account · Duora",
    faltaConfirmar: "You still need to confirm your age.",
    confirmarIdade: "Confirm my age",
    selo: "Verified account",
    descricaoDoSelo: "We confirmed that you're 18 or older.",
    encontrar: "Meet someone",
    tituloDoPerfil: "Your profile",
    meuPerfil: "My profile",
    preferencias: "Hangout preferences",
    tituloDosAvisos: "Notifications",
    avisosAtivos: "You get a notification when someone compatible is waiting.",
    avisosInativos: "Get a notification when someone compatible is waiting.",
    desativarAvisos: "Turn off notifications",
    sair: "Sign out",
    saindo: "Signing out…",
    falhaAoSair: "We couldn't sign you out. Try again in a moment.",
    tituloDaExclusao: "Delete account",
    avisoDaExclusao: "Erases your personal data. This can't be undone.",
    excluir: "Delete account",
    excluindo: "Deleting…",
    tituloDoDialogo: "Delete your account?",
    textoDoDialogo: "We'll erase your personal data now. This can't be undone.",
    falhaAoExcluir: "We couldn't delete your account. Try again in a moment.",
    tituloExcluida: "Account deleted",
    tituloDaAbaExcluida: "Account deleted · Duora",
    voltarAoTerraco: VOLTAR_AO_TERRACO,
  },
});

/** A casca de conta na primeira carga, enquanto a tela pedida chega. */
export const CASCA = emIdioma({
  pt: {
    carregando: "Carregando…",
  },
  en: {
    carregando: "Loading…",
  },
});

/** Falha de qualquer rota da casca: a leitura da conta, o download da tela ou o desenho dela. */
export const ERRO_DA_CONTA = emIdioma({
  pt: {
    tituloIndisponivel: "Conta indisponível",
    tituloDaAbaIndisponivel: "Conta indisponível · Duora",
    titulo: "Não conseguimos abrir esta página",
    tituloDaAba: "Página indisponível · Duora",
    /** Vale para a leitura da conta, o download da tela e erro ao desenhá-la. */
    falha: "Pode ter sido a conexão ou uma falha nossa. Tente de novo em instantes.",
    tentarDeNovo: "Tentar de novo",
    voltarAoTerraco: VOLTAR_AO_TERRACO,
  },
  en: {
    tituloIndisponivel: "Account unavailable",
    tituloDaAbaIndisponivel: "Account unavailable · Duora",
    titulo: "We couldn't open this page",
    tituloDaAba: "Page unavailable · Duora",
    falha: "It may have been the connection or a problem on our side. Try again in a moment.",
    tentarDeNovo: "Try again",
    voltarAoTerraco: VOLTAR_AO_TERRACO,
  },
});

const ESPERA = emIdioma({
  pt: (minutos: number): string =>
    `Muitas tentativas. Tente de novo em ${String(minutos)} ${minutos === 1 ? "minuto" : "minutos"}.`,
  en: (minutos) => `Too many attempts. Try again in ${String(minutos)} ${minutos === 1 ? "minute" : "minutes"}.`,
});

/** Texto do 429: o Retry-After em segundos vira minutos inteiros, arredondados para cima, nunca menos de 1. */
export function textoDeEspera(segundos: number): string {
  const minutos = Math.max(1, Math.ceil(segundos / 60));
  return ESPERA(minutos);
}
