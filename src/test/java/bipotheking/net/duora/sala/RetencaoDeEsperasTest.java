package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.sala.dominio.Espera;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RetencaoDeEsperasTest extends BancoDeTeste {

  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private RepositorioDeEsperas esperas;

  private PoliticaDeRetencao esperasConcluidas() {
    return politicas.stream()
        .filter(p -> p.nome().equals("esperas-concluidas"))
        .findFirst()
        .orElseThrow();
  }

  private void saiuHa(Duration tempo) {
    Instant saiuEm = INICIO.minus(tempo);
    esperas.registrar(new Espera(saiuEm.minus(Duration.ofMinutes(3)), saiuEm, true));
  }

  private long linhas() {
    return jdbc.sql("select count(*) from espera_concluida").query(Long.class).single();
  }

  @Test
  void quinzeDiasEUmSegundoSai() {
    saiuHa(Duration.ofDays(15).plusSeconds(1));

    int apagadas = esperasConcluidas().expirar(INICIO.minus(esperasConcluidas().prazo()));

    assertThat(apagadas).isOne();
    assertThat(linhas()).isZero();
  }

  @Test
  void quatorzeDiasFica() {
    saiuHa(Duration.ofDays(14));

    int apagadas = esperasConcluidas().expirar(INICIO.minus(esperasConcluidas().prazo()));

    assertThat(apagadas).isZero();
    assertThat(linhas()).isOne();
  }

  @Test
  void tamanhoContaAEsperaVencida() {
    saiuHa(Duration.ofDays(16));

    assertThat(esperasConcluidas().tamanho()).isOne();
  }
}
