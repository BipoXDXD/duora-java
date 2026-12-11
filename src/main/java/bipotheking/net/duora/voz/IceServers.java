package bipotheking.net.duora.voz;

import java.util.List;
import java.util.Objects;

/** Material temporário para o cliente autorizado; o diagnóstico nunca mostra os valores. */
public record IceServers(List<String> urls, String username, String credential, long ttlSegundos) {

  /** Sem provedor de TURN: o navegador negocia sozinho, o que só vale quando relay é opcional. */
  public static final IceServers SEM_SERVIDORES = new IceServers(List.of(), "", "", 600);

  public IceServers {
    urls = List.copyOf(urls);
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(credential, "credential");
  }

  @Override
  public String toString() {
    return "IceServers[urls="
        + urls.size()
        + ", username=***, credential=***, ttlSegundos="
        + ttlSegundos
        + "]";
  }
}
