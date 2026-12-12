// Os textos do FaceLivenessDetectorCore nos dois idiomas; o português tem gênero neutro. O
// `satisfies` obriga a cobrir toda chave do pacote: uma chave nova apareceria com o texto do pacote. O
// pacote não exporta o LivenessDisplayText; a prop displayText do Core é ele. O import é só de tipo
// (some no build): o Amplify não entra no chunk de quem importa estes textos.

import type { FaceLivenessDetectorCoreProps } from "@aws-amplify/ui-react-liveness";
import { emIdioma } from "../../idioma/idioma";

type LivenessDisplayText = NonNullable<FaceLivenessDetectorCoreProps["displayText"]>;

/**
 * As chaves antigas do aviso de luz, com o erro de digitação e marcadas como obsoletas: o pacote dá
 * preferência às novas e só lê as antigas quando as novas faltam (getDisplayText).
 */
type ChavesObsoletas = `photosensitivyWarning${"Body" | "Heading" | "Info" | "Label"}Text`;

/** Todas as chaves do displayText, menos as obsoletas. */
export type TextosDoDetector = Required<Omit<LivenessDisplayText, ChavesObsoletas>>;

const AVISO_DE_LUZ = emIdioma({
  pt: {
    corpo: "Este procedimento pode exibir luzes coloridas. Cancele se causar desconforto.",
    titulo: "Sensibilidade à luz",
    informacao: "Informações sobre sensibilidade à luz",
    rotulo: "Aviso de sensibilidade à luz",
  },
  en: {
    corpo: "This check may show colored lights. Cancel if it makes you uncomfortable.",
    titulo: "Light sensitivity",
    informacao: "Information about light sensitivity",
    rotulo: "Light sensitivity warning",
  },
});

export const TEXTOS_DO_DETECTOR = emIdioma({
  pt: {
    startScreenBeginCheckText: "Iniciar captura",
    cancelLivenessCheckText: "Cancelar",
    hintCenterFaceText: "Centralize o rosto",
    hintCenterFaceInstructionText: "Mantenha o rosto inteiro visível e centralizado.",
    hintMoveFaceFrontOfCameraText: "Posicione o rosto diante da câmera",
    hintTooManyFacesText: "Só uma pessoa por vez",
    hintFaceDetectedText: "Rosto encontrado",
    hintCanNotIdentifyText: "Não foi possível encontrar o rosto",
    hintTooCloseText: "Afaste-se um pouco",
    hintTooFarText: "Aproxime-se um pouco",
    hintConnectingText: "Conectando…",
    hintVerifyingText: "Conferindo a selfie…",
    hintCheckCompleteText: "Captura concluída",
    hintIlluminationTooBrightText: "Reduza a iluminação direta",
    hintIlluminationTooDarkText: "Procure um local mais iluminado",
    hintIlluminationNormalText: "Iluminação adequada",
    hintHoldFaceForFreshnessText: "Mantenha a posição",
    hintFaceOffCenterText: "Centralize o rosto",
    hintMatchIndicatorText: "Siga a orientação na tela",
    cameraNotFoundHeadingText: "Câmera indisponível",
    cameraNotFoundMessageText: "Conecte uma câmera ou tente outro dispositivo.",
    cameraMinSpecificationsHeadingText: "Câmera incompatível",
    cameraMinSpecificationsMessageText: "Tente outro dispositivo compatível.",
    retryCameraPermissionsText: "Permitir câmera novamente",
    waitingCameraPermissionText: "Aguardando sua permissão para usar a câmera",
    a11yVideoLabelText: "Prévia da câmera para a selfie",
    recordingIndicatorText: "Capturando",
    goodFitCaptionText: "Posição adequada",
    goodFitAltText: "Rosto centralizado no enquadramento",
    tooFarCaptionText: "Muito distante",
    tooFarAltText: "Rosto distante do enquadramento",
    photosensitivityWarningBodyText: AVISO_DE_LUZ.corpo,
    photosensitivityWarningHeadingText: AVISO_DE_LUZ.titulo,
    photosensitivityWarningInfoText: AVISO_DE_LUZ.informacao,
    photosensitivityWarningLabelText: AVISO_DE_LUZ.rotulo,
    errorLabelText: "Não foi possível concluir",
    tryAgainText: "Tentar novamente",
    connectionTimeoutHeaderText: "Conexão interrompida",
    connectionTimeoutMessageText: "Verifique a conexão e tente novamente.",
    timeoutHeaderText: "Tempo esgotado",
    timeoutMessageText: "Inicie uma nova captura.",
    faceDistanceHeaderText: "Ajuste a posição",
    faceDistanceMessageText: "Centralize o rosto e siga as orientações.",
    multipleFacesHeaderText: "Mais de um rosto",
    multipleFacesMessageText: "Fique sem outra pessoa no quadro.",
    clientHeaderText: "Captura indisponível",
    clientMessageText: "Verifique a permissão de câmera ou tente outro dispositivo.",
    serverHeaderText: "Serviço indisponível",
    serverMessageText: "Tente novamente mais tarde.",
    landscapeHeaderText: "Ajuste a orientação",
    landscapeMessageText: "Mantenha o dispositivo na orientação indicada.",
    portraitMessageText: "Mantenha o dispositivo na vertical.",
  } satisfies TextosDoDetector,
  en: {
    startScreenBeginCheckText: "Start capture",
    cancelLivenessCheckText: "Cancel",
    hintCenterFaceText: "Center your face",
    hintCenterFaceInstructionText: "Keep your whole face visible and centered.",
    hintMoveFaceFrontOfCameraText: "Place your face in front of the camera",
    hintTooManyFacesText: "Only one person at a time",
    hintFaceDetectedText: "Face found",
    hintCanNotIdentifyText: "We couldn't find your face",
    hintTooCloseText: "Move back a little",
    hintTooFarText: "Move a little closer",
    hintConnectingText: "Connecting…",
    hintVerifyingText: "Checking your selfie…",
    hintCheckCompleteText: "Capture finished",
    hintIlluminationTooBrightText: "Move out of direct light",
    hintIlluminationTooDarkText: "Find a brighter place",
    hintIlluminationNormalText: "The lighting is good",
    hintHoldFaceForFreshnessText: "Hold still",
    hintFaceOffCenterText: "Center your face",
    hintMatchIndicatorText: "Follow the guidance on the screen",
    cameraNotFoundHeadingText: "Camera unavailable",
    cameraNotFoundMessageText: "Connect a camera or try another device.",
    cameraMinSpecificationsHeadingText: "Camera not supported",
    cameraMinSpecificationsMessageText: "Try another device that's supported.",
    retryCameraPermissionsText: "Allow the camera again",
    waitingCameraPermissionText: "Waiting for your permission to use the camera",
    a11yVideoLabelText: "Camera preview for the selfie",
    recordingIndicatorText: "Capturing",
    goodFitCaptionText: "Good position",
    goodFitAltText: "Face centered in the frame",
    tooFarCaptionText: "Too far",
    tooFarAltText: "Face far from the frame",
    photosensitivityWarningBodyText: AVISO_DE_LUZ.corpo,
    photosensitivityWarningHeadingText: AVISO_DE_LUZ.titulo,
    photosensitivityWarningInfoText: AVISO_DE_LUZ.informacao,
    photosensitivityWarningLabelText: AVISO_DE_LUZ.rotulo,
    errorLabelText: "We couldn't finish",
    tryAgainText: "Try again",
    connectionTimeoutHeaderText: "Connection lost",
    connectionTimeoutMessageText: "Check your connection and try again.",
    timeoutHeaderText: "Time ran out",
    timeoutMessageText: "Start a new capture.",
    faceDistanceHeaderText: "Adjust your position",
    faceDistanceMessageText: "Center your face and follow the guidance.",
    multipleFacesHeaderText: "More than one face",
    multipleFacesMessageText: "Make sure no one else is in the frame.",
    clientHeaderText: "Capture unavailable",
    clientMessageText: "Check the camera permission or try another device.",
    serverHeaderText: "Service unavailable",
    serverMessageText: "Try again later.",
    landscapeHeaderText: "Adjust the orientation",
    landscapeMessageText: "Hold your device the way the screen shows.",
    portraitMessageText: "Hold your device upright.",
  },
});
