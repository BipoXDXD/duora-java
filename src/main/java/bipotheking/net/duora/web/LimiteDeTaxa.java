package bipotheking.net.duora.web;

import bipotheking.net.duora.web.LimitesDeTaxa.Regra;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Clock;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * Limite de taxa em memória: um balde (token bucket) por regra e chave, que enche de novo inteiro a
 * cada período. O balde some do cache depois de um período sem uso, quando já estaria cheio.
 */
@Component
public class LimiteDeTaxa {

  private static final long MAXIMO_DE_BALDES = 100_000;
  private static final int BYTES_DO_PREFIXO_IPV6 = 8;

  private final LimitesDeTaxa limites;
  private final RelogioDoBucket relogioDoBucket;
  private final Cache<ChaveDoBalde, Bucket> baldes;

  LimiteDeTaxa(LimitesDeTaxa limites, Clock relogio) {
    this.limites = limites;
    this.relogioDoBucket = new RelogioDoBucket(relogio);
    this.baldes =
        Caffeine.newBuilder()
            .maximumSize(MAXIMO_DE_BALDES)
            .expireAfter(
                Expiry.accessing((ChaveDoBalde chave, Bucket balde) -> chave.regra().periodo()))
            .ticker(relogioDoBucket::currentTimeNanos)
            .build();
  }

  /**
   * Gasta uma ficha da regra para a chave.
   *
   * @throws LimiteExcedido se o balde estiver vazio
   * @throws IllegalStateException se a regra não estiver configurada
   */
  public void consumir(String regra, String chave) {
    ChaveDoBalde chaveDoBalde = new ChaveDoBalde(regra, regraConfigurada(regra), chave);
    ConsumptionProbe tentativa =
        baldes.get(chaveDoBalde, this::novoBalde).tryConsumeAndReturnRemaining(1);
    if (!tentativa.isConsumed()) {
      throw new LimiteExcedido(tentativa.getNanosToWaitForRefill());
    }
  }

  /**
   * Como {@link #consumir}, com o IP de origem como chave. Um cliente IPv6 costuma ter um /64
   * inteiro para alternar, então o prefixo é a chave; IPv4 entra completo.
   */
  public void consumirPorIp(String regra, String ip) {
    consumir(regra, redeDe(ip));
  }

  private static String redeDe(String ip) {
    if (ip.indexOf(':') < 0) {
      return ip;
    }
    InetAddress endereco = InetAddress.ofLiteral(ip);
    if (!(endereco instanceof Inet6Address)) {
      return endereco.getHostAddress();
    }
    return HexFormat.of().formatHex(endereco.getAddress(), 0, BYTES_DO_PREFIXO_IPV6) + "/64";
  }

  /** Esvazia o cache de baldes. Existe para isolar os testes que dividem o mesmo contexto. */
  void esquecerBaldes() {
    baldes.invalidateAll();
  }

  private Regra regraConfigurada(String regra) {
    Regra configurada = limites.regras().get(regra);
    if (configurada == null) {
      throw new IllegalStateException("Regra de limite de taxa não configurada: " + regra);
    }
    return configurada;
  }

  private Bucket novoBalde(ChaveDoBalde chave) {
    long capacidade = (long) chave.regra().capacidade() * limites.multiplicador();
    return Bucket.builder()
        .addLimit(l -> l.capacity(capacidade).refillIntervally(capacidade, chave.regra().periodo()))
        .withCustomTimePrecision(relogioDoBucket)
        .build();
  }

  /** Equivale a {@code nome:chave}; a regra vai junto para o cache saber quando expirar. */
  private record ChaveDoBalde(String nome, Regra regra, String chave) {}
}
