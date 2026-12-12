// Textos fixos das telas de perfil. As mensagens de negócio (validação do servidor) vêm da API.

import type { Genero, Intencao, Orientacao, Pronomes, Raio } from "../../api/perfil";
import { emIdioma } from "../../idioma/idioma";

/** A navegação entre as telas de perfil, no topo de cada uma. */
export const NAVEGACAO_DO_PERFIL = emIdioma({
  pt: {
    rotulo: "Seu perfil",
    meuPerfil: "Meu perfil",
    preferencias: "Preferências",
    namoro: "Namoro",
    orientacao: "Orientação",
    minhaConta: "Minha conta",
    voltarAoTerraco: "Voltar ao terraço",
  },
  en: {
    rotulo: "Your profile",
    meuPerfil: "My profile",
    preferencias: "Preferences",
    namoro: "Dating",
    orientacao: "Orientation",
    minhaConta: "My account",
    voltarAoTerraco: "Back to the terrace",
  },
});

export const MEU_PERFIL = emIdioma({
  pt: {
    titulo: "Meu perfil",
    tituloDaAba: "Meu perfil · Duora",
    introducao: "Seu perfil é o que as pessoas veem quando encontram você.",
    rotuloDoApelido: "Apelido",
    dicaDoApelido: "Até 20 caracteres.",
    rotuloDosPronomes: "Pronomes (opcional)",
    naoMostrar: "Não mostrar",
    rotuloDaDescricaoDosPronomes: "Seus pronomes",
    dicaDaDescricaoDosPronomes: "Até 20 caracteres.",
    rotuloDasIntencoes: "Como você quer usar o Duora",
    rotuloDaBio: "Sobre você",
    dicaDaBio: "Opcional.",
    salvar: "Salvar perfil",
    salvando: "Salvando…",
    avisoDeTirarNamoro: "Ao salvar sem Namoro, apagamos seu gênero e quem você quer conhecer.",
    salvo: "Perfil salvo.",
    versaoObsoleta: "Seu perfil mudou em outro aparelho. Confira e salve de novo.",
    falha: "Não conseguimos salvar seu perfil. Tente de novo em instantes.",
    tituloDoCartao: "Como os outros veem você",
    explicacaoDoCartao: "Quem encontra você vê a foto borrada. A nítida fica para suas conexões.",
    contador: (caracteres: number, maximo: number) => `${String(caracteres)}/${String(maximo)}`,
  },
  en: {
    titulo: "My profile",
    tituloDaAba: "My profile · Duora",
    introducao: "Your profile is what people see when they meet you.",
    rotuloDoApelido: "Nickname",
    dicaDoApelido: "Up to 20 characters.",
    rotuloDosPronomes: "Pronouns (optional)",
    naoMostrar: "Don't show",
    rotuloDaDescricaoDosPronomes: "Your pronouns",
    dicaDaDescricaoDosPronomes: "Up to 20 characters.",
    rotuloDasIntencoes: "How you want to use Duora",
    rotuloDaBio: "About you",
    dicaDaBio: "Optional.",
    salvar: "Save profile",
    salvando: "Saving…",
    avisoDeTirarNamoro: "If you save without Dating, we'll delete your gender and who you'd like to meet.",
    salvo: "Profile saved.",
    versaoObsoleta: "Your profile changed on another device. Check it and save again.",
    falha: "We couldn't save your profile. Try again in a moment.",
    tituloDoCartao: "How others see you",
    explicacaoDoCartao: "People you meet see a blurred photo. Only your connections see the clear one.",
    contador: (caracteres: number, maximo: number) => `${String(caracteres)}/${String(maximo)}`,
  },
});

export const FOTO = emIdioma({
  pt: {
    titulo: "Foto",
    alt: (apelido: string | null) => (apelido === null ? "Sua foto" : `Foto de ${apelido}`),
    semFoto: "Você ainda não tem foto. Até ter uma aprovada, os outros veem uma silhueta.",
    aguardando: "Aguardando aprovação. Até lá, os outros veem uma silhueta.",
    novaAguardando: "Foto nova aguardando aprovação. Até lá, vale a anterior.",
    recusada: "Sua última foto não foi aprovada.",
    politica:
      "Sem nudez, sexo, violência explícita ou conteúdo chocante. Toda foto passa por aprovação antes de aparecer.",
    dica: "JPEG, PNG ou WebP, até 5 MB.",
    escolher: "Escolher foto",
    escolherOutra: "Escolher outra",
    previa: "Prévia da foto escolhida",
    enviar: "Enviar foto",
    enviando: "Enviando…",
    enviada: "Foto enviada. Ela aparece depois da aprovação.",
    aprovada: "Foto aprovada. Ela já aparece no seu perfil.",
    remover: "Remover foto",
    removendo: "Removendo…",
    removida: "Foto removida. Outras pessoas voltam a ver uma silhueta.",
    removerTitulo: "Remover a foto?",
    removerTexto:
      "A foto sai do seu perfil e outras pessoas passam a ver uma silhueta. Você pode enviar outra quando quiser.",
    removerConfirmar: "Remover",
    removerFalhou: "Não conseguimos remover a foto agora. Tente de novo em instantes.",
    grande: "A foto pode ter até 5 MB. Escolha uma menor.",
    formato: "Envie uma foto em JPEG, PNG ou WebP.",
    invalida: "Não conseguimos abrir esta foto. Escolha outra.",
    indisponivel: "Não conseguimos enviar a foto agora. Tente de novo em instantes.",
    tentarDeNovo: "Tentar de novo",
  },
  en: {
    titulo: "Photo",
    alt: (apelido: string | null) => (apelido === null ? "Your photo" : `Photo of ${apelido}`),
    semFoto: "You don't have a photo yet. Until one is approved, others see a silhouette.",
    aguardando: "Waiting for approval. Until then, others see a silhouette.",
    novaAguardando: "Your new photo is waiting for approval. Until then, others see the previous one.",
    recusada: "Your last photo wasn't approved.",
    politica: "No nudity, sex, graphic violence, or shocking content. Every photo is reviewed before it appears.",
    dica: "JPEG, PNG, or WebP, up to 5 MB.",
    escolher: "Choose photo",
    escolherOutra: "Choose another",
    previa: "Preview of the photo you chose",
    enviar: "Send photo",
    enviando: "Sending…",
    enviada: "Photo sent. It will appear once it's approved.",
    aprovada: "Photo approved. It's on your profile now.",
    remover: "Remove photo",
    removendo: "Removing…",
    removida: "Photo removed. Others see a silhouette again.",
    removerTitulo: "Remove your photo?",
    removerTexto: "It will leave your profile, and others will see a silhouette. You can send another one anytime.",
    removerConfirmar: "Remove",
    removerFalhou: "We couldn't remove your photo right now. Try again in a moment.",
    grande: "Photos can be up to 5 MB. Choose a smaller one.",
    formato: "Send a JPEG, PNG, or WebP photo.",
    invalida: "We couldn't open this photo. Choose another one.",
    indisponivel: "We couldn't send your photo right now. Try again in a moment.",
    tentarDeNovo: "Try again",
  },
});

export const PAUSA = emIdioma({
  pt: {
    titulo: "Pausar a conta",
    explicacao:
      "Enquanto a conta estiver pausada, você não entra na fila nem recebe avisos de pessoas compatíveis. Suas conexões e conversas continuam.",
    pausar: "Pausar",
    pausando: "Pausando…",
    faixa: "Sua conta está pausada.",
    voltar: "Voltar a aparecer",
    voltando: "Voltando…",
    falha: "Não conseguimos mudar a pausa. Tente de novo em instantes.",
  },
  en: {
    titulo: "Pause your account",
    explicacao:
      "While your account is paused, you can't join the queue, and we won't notify you about compatible people. Your connections and conversations stay as they are.",
    pausar: "Pause",
    pausando: "Pausing…",
    faixa: "Your account is paused.",
    voltar: "Make yourself visible again",
    voltando: "Making you visible…",
    falha: "We couldn't make that change. Try again in a moment.",
  },
});

/** Os rótulos das escolhas, na ordem do contrato. */
export const ROTULO_DOS_PRONOMES = emIdioma({
  pt: {
    ELA_DELA: "ela/dela",
    ELE_DELE: "ele/dele",
    ELU_DELU: "elu/delu",
    OUTROS: "Prefiro descrever",
  } satisfies Record<Pronomes, string>,
  en: {
    ELA_DELA: "she/her",
    ELE_DELE: "he/him",
    ELU_DELU: "they/them",
    OUTROS: "Prefer to describe",
  },
});

export const ROTULO_DAS_INTENCOES = emIdioma({
  pt: {
    AMIZADE: "Amizade",
    NAMORO: "Namoro",
  } satisfies Record<Intencao, string>,
  en: {
    AMIZADE: "Friendship",
    NAMORO: "Dating",
  },
});

/** As recusas do formulário antes do envio. */
export const ERROS_DO_PERFIL = emIdioma({
  pt: {
    semApelido: "Escreva um apelido.",
    apelidoLongo: "Use até 20 caracteres.",
    apelidoInvisivel: "Tire os caracteres invisíveis do apelido. Eles costumam vir junto ao colar um texto.",
    descricaoDosPronomes: "Escreva seus pronomes com até 20 caracteres.",
    semIntencao: "Marque Amizade, Namoro ou as duas.",
    bioLonga: "Use até 280 caracteres.",
    bioInvisivel: "Tire os caracteres invisíveis da bio. Eles costumam vir junto ao colar um texto.",
  },
  en: {
    semApelido: "Enter a nickname.",
    apelidoLongo: "Use up to 20 characters.",
    apelidoInvisivel: "Remove the invisible characters from your nickname. They often come along with pasted text.",
    descricaoDosPronomes: "Enter your pronouns, up to 20 characters.",
    semIntencao: "Select Friendship, Dating, or both.",
    bioLonga: "Use up to 280 characters.",
    bioInvisivel: "Remove the invisible characters from your bio. They often come along with pasted text.",
  },
});

export const PREFERENCIAS = emIdioma({
  pt: {
    titulo: "Preferências de encontro",
    tituloDaAba: "Preferências de encontro · Duora",
    rotuloDaIdade: "Idade de quem você quer conhecer",
    de: "De",
    ate: "Até",
    idadeInvalida: 'Use idades de 18 a 99, com "De" menor ou igual a "Até".',
    rotuloDaDistancia: "Distância",
    ativeALocalizacao: "Ative a localização para escolher uma distância.",
    rotuloDoComoUsar: "Como usar a distância",
    soDentroDoRaio: "Só pessoas dentro do raio",
    maisPertoPrimeiro: "Prefiro quem está mais perto, mas aceito mais longe",
    salvar: "Salvar preferências",
    salvando: "Salvando…",
    salvas: "Preferências salvas.",
    versaoObsoleta: "Suas preferências mudaram em outro aparelho. Confira e salve de novo.",
    falha: "Não conseguimos salvar suas preferências. Tente de novo em instantes.",
  },
  en: {
    titulo: "Hangout preferences",
    tituloDaAba: "Hangout preferences · Duora",
    rotuloDaIdade: "Age range of people you'd like to meet",
    de: "From",
    ate: "To",
    idadeInvalida: 'Use ages from 18 to 99, with "From" no higher than "To."',
    rotuloDaDistancia: "Distance",
    ativeALocalizacao: "Turn on location to choose a distance.",
    rotuloDoComoUsar: "How to use distance",
    soDentroDoRaio: "Only people within this distance",
    maisPertoPrimeiro: "I prefer people nearby, but farther away is fine",
    salvar: "Save preferences",
    salvando: "Saving…",
    salvas: "Preferences saved.",
    versaoObsoleta: "Your preferences changed on another device. Check them and save again.",
    falha: "We couldn't save your preferences. Try again in a moment.",
  },
});

export const ROTULO_DOS_RAIOS = emIdioma({
  pt: {
    ATE_5_KM: "Até 5 km",
    ATE_20_KM: "Até 20 km",
    ATE_50_KM: "Até 50 km",
    SEM_LIMITE: "Sem limite",
  } satisfies Record<Raio, string>,
  en: {
    ATE_5_KM: "Within 5 km (3 mi)",
    ATE_20_KM: "Within 20 km (12 mi)",
    ATE_50_KM: "Within 50 km (31 mi)",
    SEM_LIMITE: "No limit",
  },
});

export const LOCALIZACAO = emIdioma({
  pt: {
    titulo: "Localização",
    explicacao: "Guardamos só uma área de cerca de 5 km, nunca o ponto exato.",
    usar: "Usar minha localização",
    esperando: "Esperando a permissão do navegador…",
    gravando: "Ativando a localização…",
    ativa: "Localização ativa (área aproximada)",
    desativar: "Desativar localização",
    desativando: "Desativando…",
    falhou: 'Não conseguimos sua localização. A distância fica em "Sem limite".',
    negada: "Para tentar de novo, libere a localização nas configurações do navegador.",
    desativada: 'Localização desativada. A distância voltou para "Sem limite".',
    falhaAoDesativar: "Não conseguimos desativar a localização. Tente de novo em instantes.",
  },
  en: {
    titulo: "Location",
    explicacao: "We only keep an area about 5 km (3 mi) wide, never your exact location.",
    usar: "Use my location",
    esperando: "Waiting for your browser's permission…",
    gravando: "Turning on location…",
    ativa: "Location is on (approximate area)",
    desativar: "Turn off location",
    desativando: "Turning off…",
    falhou: 'We couldn\'t get your location. Distance stays at "No limit."',
    negada: "To try again, allow location access in your browser settings.",
    desativada: 'Location is off. Distance is back to "No limit."',
    falhaAoDesativar: "We couldn't turn off location. Try again in a moment.",
  },
});

export const NAMORO = emIdioma({
  pt: {
    titulo: "Para namoro",
    tituloDaAba: "Para namoro · Duora",
    desligado: "O namoro está desligado. Para usar, marque Namoro em Meu perfil.",
    irParaMeuPerfil: "Ir para Meu perfil",
    aviso:
      "Gênero e interesse são dados sensíveis. Usamos só para encontrar pessoas compatíveis e nunca mostramos a ninguém. Você pode apagar quando quiser.",
    rotuloDoGenero: "Seu gênero",
    dicaDoGenero: "Escolha a opção com que você se identifica.",
    rotuloDaDescricao: "Como você se descreve",
    dicaDaDescricao: "Até 40 caracteres.",
    rotuloDosInteresses: "Quem você quer conhecer",
    consentimento: "Concordo com o uso desses dados para o pareamento",
    concordouEm: (data: string) => `Você concordou em ${data}.`,
    salvar: "Salvar dados de namoro",
    salvando: "Salvando…",
    semConsentimento: "Marque a caixa de consentimento para salvar.",
    salvos: "Dados de namoro salvos.",
    falha: "Não conseguimos salvar seus dados de namoro. Tente de novo em instantes.",
    apagar: "Apagar dados de namoro",
    tituloDoApagar: "Apagar dados de namoro?",
    textoDoApagar:
      "Apagamos seu gênero e quem você quer conhecer, e Namoro sai das suas intenções. Para voltar, preencha e concorde de novo.",
    acaoDoApagar: "Apagar dados",
    apagando: "Apagando…",
    apagados: "Dados de namoro apagados.",
    falhaAoApagar: "Não conseguimos apagar seus dados de namoro. Tente de novo em instantes.",
  },
  en: {
    titulo: "For dating",
    tituloDaAba: "For dating · Duora",
    desligado: "Dating is off. To use it, select Dating in My profile.",
    irParaMeuPerfil: "Go to My profile",
    aviso:
      "Your gender and who you'd like to meet are sensitive information. We use them only to find compatible people and never show them to anyone. You can delete them anytime.",
    rotuloDoGenero: "Your gender",
    dicaDoGenero: "Choose the option you identify with.",
    rotuloDaDescricao: "How you describe yourself",
    dicaDaDescricao: "Up to 40 characters.",
    rotuloDosInteresses: "Who you'd like to meet",
    consentimento: "I agree to the use of this information for matching",
    concordouEm: (data: string) => `You agreed on ${data}.`,
    salvar: "Save dating information",
    salvando: "Saving…",
    semConsentimento: "Check the consent box to save.",
    salvos: "Dating information saved.",
    falha: "We couldn't save your dating information. Try again in a moment.",
    apagar: "Delete dating information",
    tituloDoApagar: "Delete dating information?",
    textoDoApagar:
      "We'll delete your gender and who you'd like to meet, and Dating will be turned off in your profile. To use it again, fill this in and agree again.",
    acaoDoApagar: "Delete information",
    apagando: "Deleting…",
    apagados: "Dating information deleted.",
    falhaAoApagar: "We couldn't delete your dating information. Try again in a moment.",
  },
});

/** Os rótulos do gênero e de quem conhecer, na ordem do contrato (G1). */
export const ROTULO_DO_GENERO = emIdioma({
  pt: {
    MULHER: "Mulher",
    HOMEM: "Homem",
    PESSOA_NAO_BINARIA: "Pessoa não binária",
    OUTRO: "Prefiro descrever",
  } satisfies Record<Genero, string>,
  en: {
    MULHER: "Woman",
    HOMEM: "Man",
    PESSOA_NAO_BINARIA: "Nonbinary",
    OUTRO: "Prefer to describe",
  },
});

export const ROTULO_DO_INTERESSE = emIdioma({
  pt: {
    MULHER: "Mulheres",
    HOMEM: "Homens",
    PESSOA_NAO_BINARIA: "Pessoas não binárias",
    OUTRO: "Pessoas que se descrevem de outra forma",
  } satisfies Record<Genero, string>,
  en: {
    MULHER: "Women",
    HOMEM: "Men",
    PESSOA_NAO_BINARIA: "Nonbinary people",
    OUTRO: "People who describe themselves another way",
  },
});

/** As recusas do formulário de namoro antes do envio. */
export const ERROS_DO_NAMORO = emIdioma({
  pt: {
    semGenero: "Escolha seu gênero.",
    descricao: "Escreva como você se descreve, com até 40 caracteres.",
    semInteresse: "Marque ao menos uma opção.",
  },
  en: {
    semGenero: "Choose your gender.",
    descricao: "Enter how you describe yourself, up to 40 characters.",
    semInteresse: "Select at least one option.",
  },
});

export const ORIENTACAO = emIdioma({
  pt: {
    titulo: "Orientação",
    tituloDaAba: "Orientação · Duora",
    aviso:
      "Orientação é um dado sensível. É opcional, nunca entra no pareamento e só aparece para suas conexões se você quiser.",
    rotulo: "Sua orientação",
    rotuloDaDescricao: "Como você descreve sua orientação",
    dicaDaDescricao: "Até 40 caracteres.",
    mostrar: "Mostrar para minhas conexões",
    consentimento: "Concordo em guardar minha orientação no Duora",
    concordouEm: (data: string) => `Você concordou em ${data}.`,
    salvar: "Salvar orientação",
    salvando: "Salvando…",
    semConsentimento: "Marque a caixa de consentimento para salvar.",
    salva: "Orientação salva.",
    falha: "Não conseguimos salvar sua orientação. Tente de novo em instantes.",
    apagar: "Apagar orientação",
    apagando: "Apagando…",
    apagada: "Orientação apagada.",
    falhaAoApagar: "Não conseguimos apagar sua orientação. Tente de novo em instantes.",
  },
  en: {
    titulo: "Orientation",
    tituloDaAba: "Orientation · Duora",
    aviso:
      "Your orientation is sensitive information. It's optional, never used for matching, and only shown to your connections if you choose.",
    rotulo: "Your orientation",
    rotuloDaDescricao: "How you describe your orientation",
    dicaDaDescricao: "Up to 40 characters.",
    mostrar: "Show to my connections",
    consentimento: "I agree to Duora keeping my orientation",
    concordouEm: (data: string) => `You agreed on ${data}.`,
    salvar: "Save orientation",
    salvando: "Saving…",
    semConsentimento: "Check the consent box to save.",
    salva: "Orientation saved.",
    falha: "We couldn't save your orientation. Try again in a moment.",
    apagar: "Delete orientation",
    apagando: "Deleting…",
    apagada: "Orientation deleted.",
    falhaAoApagar: "We couldn't delete your orientation. Try again in a moment.",
  },
});

/** Os rótulos da orientação, na ordem do contrato (D4). */
export const ROTULO_DA_ORIENTACAO = emIdioma({
  pt: {
    HETEROSSEXUAL: "Heterossexual",
    GAY: "Gay",
    LESBICA: "Lésbica",
    BISSEXUAL: "Bissexual",
    PANSEXUAL: "Pansexual",
    ASSEXUAL: "Assexual",
    DEMISSEXUAL: "Demissexual",
    QUEER: "Queer",
    QUESTIONANDO: "Questionando",
    OUTRA: "Prefiro descrever",
  } satisfies Record<Orientacao, string>,
  en: {
    HETEROSSEXUAL: "Straight",
    GAY: "Gay",
    LESBICA: "Lesbian",
    BISSEXUAL: "Bisexual",
    PANSEXUAL: "Pansexual",
    ASSEXUAL: "Asexual",
    DEMISSEXUAL: "Demisexual",
    QUEER: "Queer",
    QUESTIONANDO: "Questioning",
    OUTRA: "Prefer to describe",
  },
});

/** As recusas do formulário de orientação antes do envio. */
export const ERROS_DA_ORIENTACAO = emIdioma({
  pt: {
    semOrientacao: "Escolha sua orientação.",
    descricao: "Escreva como você descreve sua orientação, com até 40 caracteres.",
  },
  en: {
    semOrientacao: "Choose your orientation.",
    descricao: "Enter how you describe your orientation, up to 40 characters.",
  },
});

export const PERFIL_DE_OUTRA_PESSOA = emIdioma({
  pt: {
    tituloDaAba: (apelido: string) => `${apelido} · Duora`,
    indisponivel: "Perfil indisponível",
    tituloDaAbaIndisponivel: "Perfil indisponível · Duora",
    explicacaoDoIndisponivel: "Este perfil não existe ou não está disponível.",
    minhaConta: "Minha conta",
    voltarAoTerraco: "Voltar ao terraço",
  },
  en: {
    tituloDaAba: (apelido: string) => `${apelido} · Duora`,
    indisponivel: "Profile unavailable",
    tituloDaAbaIndisponivel: "Profile unavailable · Duora",
    explicacaoDoIndisponivel: "This profile doesn't exist or isn't available.",
    minhaConta: "My account",
    voltarAoTerraco: "Back to the terrace",
  },
});
