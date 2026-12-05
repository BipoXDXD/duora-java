package bipotheking.net.duora.admin.web;

import bipotheking.net.duora.admin.Administradores;
import bipotheking.net.duora.conta.ExigenciaAdicionalDeSessao;
import bipotheking.net.duora.conta.SessaoAtiva;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Aplica a guarda administrativa a todo o prefixo {@code /api/admin/**}. */
@Component
class ExigeAdmin implements ExigenciaAdicionalDeSessao {

  private static final Set<String> PADROES = Set.of("/api/admin/**");

  private final Administradores administradores;

  ExigeAdmin(Administradores administradores) {
    this.administradores = administradores;
  }

  @Override
  public Set<String> padroesProtegidos() {
    return PADROES;
  }

  @Override
  public void exigir(SessaoAtiva sessao) {
    administradores.exigir(sessao);
  }
}
