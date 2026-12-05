package bipotheking.net.duora.conta;

import java.util.Set;

/**
 * SPI de verificação adicional de sessão por padrão de rota (ex.: área administrativa), executada
 * pelo {@code ExigeSessao} após autenticar e validar a conta.
 */
public interface ExigenciaAdicionalDeSessao {

  Set<String> padroesProtegidos();

  void exigir(SessaoAtiva sessao);
}
