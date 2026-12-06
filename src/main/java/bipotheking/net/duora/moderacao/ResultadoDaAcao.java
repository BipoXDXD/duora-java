package bipotheking.net.duora.moderacao;

/** Resultado atômico da execução de um comando administrativo por {@link Moderacao#executar}. */
public record ResultadoDaAcao(String situacao, boolean contaBanida, boolean contaReativada) {}
