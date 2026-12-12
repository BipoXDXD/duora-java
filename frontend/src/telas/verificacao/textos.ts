// Textos fixos da verificação de idade. A espera da primeira carga e a falha de leitura são da casca
// (CASCA e ERRO_DA_CONTA, em telas/conta/textos.ts).

import { emIdioma } from "../../idioma/idioma";
import type { FalhaDoDetector } from "./etapas";

const CAMERA_NEGADA = emIdioma({
  pt: "Não conseguimos usar a câmera. Libere o acesso nas configurações do navegador e toque em Tentar de novo.",
  en: "We couldn't use the camera. Allow access in your browser settings, then select Try again.",
});
const SERVICO_FORA = emIdioma({
  pt: "O serviço de verificação não respondeu. Tente de novo em instantes.",
  en: "The verification service didn't respond. Try again in a moment.",
});

/**
 * A versão de `legal/biometria.md` cujo texto a caixa do consentimento repete. Vai no pedido de sessão:
 * com o documento já em outra versão, o servidor recusa com CONSENTIMENTO_DESATUALIZADO e a página
 * recarrega o texto novo. O ConsentimentoBiometricoTest confere que ela segue o documento.
 */
export const VERSAO_DO_CONSENTIMENTO = "2026-11-28";

/** Por falha do detector; cada uma vem com o "Tentar de novo" e as tentativas que sobram. */
const FALHAS = emIdioma({
  pt: {
    camera: CAMERA_NEGADA,
    tempo: "O tempo da selfie acabou. Comece de novo quando puder.",
    rosto: "Não conseguimos ver seu rosto direito. Centralize o rosto, com boa luz, e tente de novo.",
    outraPessoa: "Só você pode aparecer na selfie. Peça para a outra pessoa sair do quadro.",
    conexao: "A conexão caiu durante a selfie. Confira a internet e tente de novo.",
    servico: SERVICO_FORA,
    aparelho: "Esta câmera ou este navegador não deu conta da selfie. Tente em outro aparelho.",
    orientacao: "Deixe o celular em pé e tente de novo.",
    carregamento: "Não conseguimos carregar a selfie. Confira a conexão e tente de novo.",
  } satisfies Record<FalhaDoDetector, string>,
  en: {
    camera: CAMERA_NEGADA,
    tempo: "Time ran out for the selfie. Start again when you're ready.",
    rosto: "We couldn't see your face clearly. Center your face in good light and try again.",
    outraPessoa: "Only you can be in the selfie. Ask the other person to step out of the frame.",
    conexao: "The connection dropped during the selfie. Check your internet and try again.",
    servico: SERVICO_FORA,
    aparelho: "This camera or browser couldn't handle the selfie. Try another device.",
    orientacao: "Hold your phone upright and try again.",
    carregamento: "We couldn't load the selfie. Check your connection and try again.",
  },
});

export const VERIFICACAO_DE_IDADE = emIdioma({
  pt: {
    titulo: "Confirme sua idade",
    tituloDaAba: "Confirmar idade · Duora",
    paraQue: "O Duora é só para maiores de 18 anos. Para confirmar, pedimos uma selfie em vídeo de poucos segundos.",
    usoDaImagem:
      "A AWS, nos Estados Unidos, confere se há uma pessoa real diante da câmera e estima a idade. Usamos a imagem só para isso e a apagamos logo depois. Guardamos só o resultado, a data e o método.",
    dicas: ["Procure um lugar claro.", "Tire óculos escuros, boné ou máscara.", "Fique sem outra pessoa no quadro."],
    /** O aviso de luz em volta do e-mail do encarregado, que entra como link mailto. */
    avisoDeLuzAntes:
      "Durante a selfie, a tela pisca em cores. Se luzes piscando fazem mal a você, não comece: escreva para ",
    avisoDeLuzDepois: " e combinamos outro jeito de confirmar sua idade.",
    consentimento: "Concordo com o uso da minha imagem para confirmar minha idade",
    comecar: "Começar a selfie",
    semConsentimento: "Marque a caixa para começar.",
    semSuporte: "Este navegador não abre a câmera. Abra o Duora no Chrome, no Safari ou no Firefox atualizado.",
    selfieEmVideo: "Selfie em vídeo",
    abrindoCamera: "Abrindo a câmera…",
    preparando: "Preparando a selfie…",
    /** A espera do chunk do detector, que no 3G leva alguns segundos. */
    carregandoSelfie: "Carregando a selfie. Com internet lenta, pode demorar um pouco.",
    conferindo: "Conferindo a selfie…",
    cameraNegada: CAMERA_NEGADA,
    cameraAusente: "Não encontramos uma câmera neste aparelho. Use um celular ou computador com câmera.",
    cameraOcupada: "Outro app está usando a câmera. Feche esse app e tente de novo.",
    /** O mesmo texto do LIMITE_DE_VERIFICACAO do servidor. */
    limiteDoDia: "Você chegou ao limite de tentativas de hoje. Tente de novo amanhã.",
    servicoFora: SERVICO_FORA,
    tentarDeNovo: "Tentar de novo",
    voltarAoTerraco: "Voltar ao terraço",
    /** O próximo passo depois da idade confirmada. */
    montarPerfil: "Montar meu perfil",
    falhas: FALHAS,
    sessaoInvalida: "Esta selfie não vale mais. Comece de novo.",
    aprovada: {
      titulo: "Idade confirmada",
      texto: "Confirmamos que você tem 18 anos ou mais. Sua conta está ativa.",
    },
    repetir: {
      titulo: "Não deu para confirmar",
      texto: "Procure um lugar claro, tire óculos escuros e tente de novo.",
    },
    /** O texto da análise em volta do e-mail do encarregado, que entra como link mailto. */
    analise: {
      titulo: "Conta em análise",
      antes: "Precisamos de mais uma checagem. Se quiser contestar, escreva para ",
      depois: ".",
    },
    menor: {
      titulo: "Cadastro não concluído",
      texto: "O Duora é só para maiores de 18 anos. Encerramos o cadastro.",
    },
    /** O documento na faixa de dúvida: frente, verso e uma selfie nova, enviados de uma vez. */
    documento: {
      titulo: "Falta pouco",
      texto:
        "A selfie não bastou para confirmar sua idade. Envie fotos do seu RG ou da sua CNH, frente e verso, e faça uma selfie nova. Nosso parceiro de verificação, a Amazon Web Services (AWS), confere a data de nascimento e se o rosto do documento é o seu. A AWS não guarda as imagens, e nós guardamos só o resultado, a data e o método.",
      /** Em volta do e-mail do encarregado, como na análise. */
      semDocumentoAntes: "Não tem RG nem CNH? Escreva para ",
      semDocumentoDepois: ".",
      frente: "Frente do documento",
      verso: "Verso do documento",
      dica: "Com boa luz, sem reflexo e com as quatro pontas aparecendo.",
      escolherFoto: "Escolher foto",
      trocarFoto: "Trocar foto",
      fazerSelfie: "Fazer a selfie",
      faltamFotos: "Escolha as fotos da frente e do verso.",
      dicaDoEnvio: "Logo depois da selfie, enviamos tudo de uma vez.",
      enviando: "Conferindo o documento… Pode levar até 30 segundos.",
      naoLeu: "Não conseguimos ler o documento. Use boa luz, sem reflexo, com as quatro pontas aparecendo.",
      selfieVenceu: "A selfie venceu antes do envio. Faça uma nova; as fotos continuam aqui.",
      selfieNaoDeuCerto: "A selfie não deu certo. Faça uma nova; as fotos continuam aqui.",
      fotosIlegiveis: "Não conseguimos abrir as fotos. Tire as fotos de novo.",
      /** O 413: as fotos já saem reduzidas, então só um arquivo fora do comum chega aqui. */
      fotosGrandes: "As fotos ficaram grandes demais para enviar. Tire as fotos de novo.",
      fotoIlegivel: "Não conseguimos abrir esta foto. Tire outra.",
      conferenciaFora: "O serviço que confere o documento não respondeu. Tente de novo em instantes.",
      envios: (n: number): string => `Envios restantes hoje: ${String(n)}`,
    },
    tentativas: (n: number): string => `Tentativas restantes hoje: ${String(n)}`,
  },
  en: {
    titulo: "Confirm your age",
    tituloDaAba: "Confirm age · Duora",
    paraQue:
      "Duora is only for people 18 and older. To confirm your age, we ask for a video selfie that takes a few seconds.",
    usoDaImagem:
      "AWS, in the United States, checks that there's a real person in front of the camera and estimates their age. We use the image only for this and delete it right after. We keep only the result, the date, and the method.",
    dicas: ["Find a well-lit place.", "Take off sunglasses, hats, or masks.", "Make sure no one else is in the frame."],
    avisoDeLuzAntes:
      "During the selfie, the screen flashes in different colors. If flashing lights affect you, don't start: write to ",
    avisoDeLuzDepois: " and we'll work out another way to confirm your age.",
    consentimento: "I agree to the use of my image to confirm my age",
    comecar: "Start selfie",
    semConsentimento: "Check the box to start.",
    semSuporte:
      "This browser can't open the camera. Open Duora in an up-to-date version of Chrome, Safari, or Firefox.",
    selfieEmVideo: "Video selfie",
    abrindoCamera: "Opening the camera…",
    preparando: "Getting the selfie ready…",
    carregandoSelfie: "Loading the selfie. On a slow connection, it may take a little while.",
    conferindo: "Checking your selfie…",
    cameraNegada: CAMERA_NEGADA,
    cameraAusente: "We couldn't find a camera on this device. Use a phone or computer with a camera.",
    cameraOcupada: "Another app is using the camera. Close that app and try again.",
    limiteDoDia: "You've reached today's limit for attempts. Try again tomorrow.",
    servicoFora: SERVICO_FORA,
    tentarDeNovo: "Try again",
    voltarAoTerraco: "Back to the terrace",
    montarPerfil: "Set up my profile",
    falhas: FALHAS,
    sessaoInvalida: "This selfie is no longer valid. Start again.",
    aprovada: {
      titulo: "Age confirmed",
      texto: "We confirmed that you're 18 or older. Your account is active.",
    },
    repetir: {
      titulo: "We couldn't confirm your age",
      texto: "Find a well-lit place, take off any sunglasses, and try again.",
    },
    analise: {
      titulo: "Account under review",
      antes: "We need to do one more check. If you want to contest this, write to ",
      depois: ".",
    },
    menor: {
      titulo: "We can't create your account",
      texto: "Duora is only for people 18 and older.",
    },
    documento: {
      titulo: "Almost there",
      texto:
        "The selfie wasn't enough to confirm your age. Send photos of the front and back of your Brazilian ID card (RG) or Brazilian driver's license (CNH), and take a new selfie. Our verification partner, Amazon Web Services (AWS), checks the date of birth and whether the face on the ID is yours. AWS doesn't keep the images, and we keep only the result, the date, and the method.",
      semDocumentoAntes: "Don't have either one? Write to ",
      semDocumentoDepois: ".",
      frente: "Front of your ID",
      verso: "Back of your ID",
      dica: "In good light, with no glare and all four corners showing.",
      escolherFoto: "Choose photo",
      trocarFoto: "Change photo",
      fazerSelfie: "Take the selfie",
      faltamFotos: "Choose photos of the front and back.",
      dicaDoEnvio: "Right after the selfie, we send everything together.",
      enviando: "Checking your ID… This can take up to 30 seconds.",
      naoLeu: "We couldn't read your ID. Use good light, with no glare and all four corners showing.",
      selfieVenceu: "Your selfie expired before it was sent. Take a new one; your photos are still here.",
      selfieNaoDeuCerto: "That selfie didn't work. Take a new one; your photos are still here.",
      fotosIlegiveis: "We couldn't open the photos. Take them again.",
      fotosGrandes: "The photos are too large to send. Take them again.",
      fotoIlegivel: "We couldn't open this photo. Take another one.",
      conferenciaFora: "The service that checks your ID didn't respond. Try again in a moment.",
      envios: (n) => `Submissions left today: ${String(n)}`,
    },
    tentativas: (n) => `Attempts left today: ${String(n)}`,
  },
});
