package bipotheking.net.duora.encontro;

import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Estado;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Armazenamento do aggregate e de suas projeções, sempre na transação de quem chama. */
public interface RepositorioDeSalas {

  void travarEstado();

  Instant agora();

  List<Registro> todas();

  Optional<Registro> porId(String id);

  Optional<Registro> porToken(String resumo);

  Optional<Registro> porConvite(String tipo, String resumo);

  void gravar(Registro registro);

  void remover(String id);

  record Pessoa(Assento assento, String apelido, String resumoToken, @Nullable UUID conta) {
    /** A carga persistida já deve estar na forma produzida pela validação de entrada. */
    public boolean apelidoCanonico() {
      try {
        return Apelido.de(apelido).valor().equals(apelido);
      } catch (ErroApi recusa) {
        return false;
      }
    }

    @Override
    public String toString() {
      return "Pessoa[assento=" + assento + "]";
    }
  }

  record Conteudo(
      Estado estado,
      Map<Assento, Pessoa> participantes,
      @Nullable Pessoa reservado,
      Set<Assento> reivindicados,
      Map<Assento, Instant> ultimoContato) {
    public Conteudo {
      participantes = Map.copyOf(participantes);
      reivindicados = Set.copyOf(reivindicados);
      ultimoContato = Map.copyOf(ultimoContato);
    }

    @Override
    public String toString() {
      return "Conteudo[fase=" + estado.fase().nome() + "]";
    }
  }

  record Registro(
      String id,
      String tipo,
      String cenario,
      Instant abertaEm,
      Instant ultimaAcao,
      @Nullable Instant ocupaVagaDesde,
      String resumoConvite,
      @Nullable String convite,
      @Nullable Instant encerradaEm,
      @Nullable String motivo,
      @Nullable Conteudo conteudo,
      Map<Assento, String> assentosEmitidos) {
    public Registro {
      assentosEmitidos = Map.copyOf(assentosEmitidos);
    }

    public boolean deContas() {
      return !"ANONIMA".equals(tipo);
    }

    @Override
    public String toString() {
      return "Registro[id=" + id + ", tipo=" + tipo + "]";
    }
  }
}
