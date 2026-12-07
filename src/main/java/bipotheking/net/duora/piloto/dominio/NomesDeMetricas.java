package bipotheking.net.duora.piloto.dominio;

import java.util.List;

/** Nomes exatos das métricas diárias gravadas em {@code metrica_diaria}. */
public final class NomesDeMetricas {

  public static final String ENCONTROS_PUBLICOS = "encontros_publicos";
  public static final String ENCONTROS_PRIVADOS = "encontros_privados";
  public static final String ENCONTROS_CONCLUIDOS = "encontros_concluidos";
  public static final String ESTREANTES = "estreantes";
  public static final String RETORNARAM_14D = "retornaram_14d";
  public static final String DECISOES_COMPLETAS = "decisoes_completas";
  public static final String SIM_MUTUO = "sim_mutuo";
  public static final String CONVERSAS_INICIADAS = "conversas_iniciadas";
  public static final String DENUNCIAS = "denuncias";
  public static final String DENUNCIAS_PARECE_MENOR = "denuncias_parece_menor";
  public static final String DENUNCIAS_IMAGEM_SENSIVEL = "denuncias_imagem_sensivel";
  public static final String DENUNCIAS_ASSEDIO = "denuncias_assedio";
  public static final String DENUNCIAS_SPAM_OU_GOLPE = "denuncias_spam_ou_golpe";
  public static final String DENUNCIAS_OUTRO = "denuncias_outro";
  public static final String BANIMENTOS = "banimentos";
  public static final String DENUNCIAS_RESOLVIDAS = "denuncias_resolvidas";
  public static final String DENUNCIAS_NO_PRAZO = "denuncias_no_prazo";
  public static final String CONTAS_NOVAS = "contas_novas";
  public static final String FEEDBACK_SIM = "feedback_sim";
  public static final String FEEDBACK_TALVEZ = "feedback_talvez";
  public static final String FEEDBACK_NAO = "feedback_nao";
  public static final String ESPERA_VAGA_MAX_SEGUNDOS = "espera_vaga_max_segundos";

  public static final List<String> TODOS =
      List.of(
          ENCONTROS_PUBLICOS,
          ENCONTROS_PRIVADOS,
          ENCONTROS_CONCLUIDOS,
          ESTREANTES,
          RETORNARAM_14D,
          DECISOES_COMPLETAS,
          SIM_MUTUO,
          CONVERSAS_INICIADAS,
          DENUNCIAS,
          DENUNCIAS_PARECE_MENOR,
          DENUNCIAS_IMAGEM_SENSIVEL,
          DENUNCIAS_ASSEDIO,
          DENUNCIAS_SPAM_OU_GOLPE,
          DENUNCIAS_OUTRO,
          BANIMENTOS,
          DENUNCIAS_RESOLVIDAS,
          DENUNCIAS_NO_PRAZO,
          CONTAS_NOVAS,
          FEEDBACK_SIM,
          FEEDBACK_TALVEZ,
          FEEDBACK_NAO,
          ESPERA_VAGA_MAX_SEGUNDOS);

  private NomesDeMetricas() {}
}
