package bipotheking.net.duora.web;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Rotas da casca de conta abertas direto no navegador (link de e-mail, recarga, favorito): o Spring
 * encaminha cada uma ao index.html, e o despacho do front decide quem monta. Espelha {@code
 * frontend/src/rotas/caminhosDaCasca.ts} ({@code RotasDoSpaTest} trava a igualdade). Nenhuma começa
 * por /app/, reservado aos bundles com cache imutável; o {@link CabecalhosDeSeguranca} serve estas
 * rotas e as dos {@link #PREFIXOS} com {@code no-cache}, como o index.html.
 */
@Configuration
public class RotasDoSpa implements WebMvcConfigurer {

  /**
   * A prova de vida: o {@link CabecalhosDeSeguranca} serve só este caminho, exato, com a CSP e a
   * Permissions-Policy da verificação. Espelha {@code CAMINHO_DA_VERIFICACAO} de {@code
   * caminhosDaCasca.ts}.
   */
  public static final String CAMINHO_DA_VERIFICACAO = "/verificacao";

  /** O cenário autenticado tem boot próprio, fora das rotas da casca de conta. */
  public static final String CAMINHO_DO_ENCONTRO = "/encontro";

  public static final List<String> CAMINHOS =
      List.of(
          "/entrar",
          "/entrar/confirmar",
          "/cadastro",
          CAMINHO_DA_VERIFICACAO,
          "/conta",
          "/conta/indisponivel",
          "/recurso",
          "/termos",
          "/privacidade",
          "/seguranca",
          "/denunciar",
          "/encarregado",
          "/perfil",
          "/perfil/preferencias",
          "/perfil/namoro",
          "/perfil/orientacao",
          "/encontrar",
          "/encontrar/fila",
          "/encontrar/convite",
          "/conexoes",
          "/convite",
          "/admin",
          "/admin/denuncias",
          "/admin/fotos",
          "/admin/denuncias-publicas",
          "/admin/recursos",
          "/admin/casos",
          "/admin/auditoria",
          "/admin/piloto",
          "/admin/metricas");

  /**
   * Prefixos das rotas com identificadores. Somente os padrões declarados abaixo encaminham ao
   * index; caminhos incompletos ou segmentos extras continuam 404. Espelha {@code
   * PREFIXOS_DA_CASCA} de {@code caminhosDaCasca.ts}.
   */
  public static final List<String> PREFIXOS =
      List.of("/perfis/", "/encontros/", "/conexoes/", "/admin/");

  private static final String INDEX = "forward:/index.html";

  @Override
  public void addViewControllers(ViewControllerRegistry registro) {
    CAMINHOS.forEach(caminho -> registro.addViewController(caminho).setViewName(INDEX));
    registro.addViewController(CAMINHO_DO_ENCONTRO).setViewName(INDEX);
    registro.addViewController("/perfis/{contaId}").setViewName(INDEX);
    registro.addViewController("/encontros/{encontroId}/decisao").setViewName(INDEX);
    registro.addViewController("/conexoes/{conexaoId}").setViewName(INDEX);
    registro.addViewController("/conexoes/{conexaoId}/perfil").setViewName(INDEX);
    registro.addViewController("/admin/denuncias/{denunciaId}").setViewName(INDEX);
    registro.addViewController("/admin/casos/{casoId}").setViewName(INDEX);
  }
}
