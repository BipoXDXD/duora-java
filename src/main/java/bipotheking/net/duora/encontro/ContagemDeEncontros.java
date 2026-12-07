package bipotheking.net.duora.encontro;

/**
 * Contagem diária de encontros iniciados, concluídos e de estreias/retornos sem contas de teste.
 */
public record ContagemDeEncontros(
    int publicos, int privados, int concluidos, int estreantes, int retornaram14d) {}
