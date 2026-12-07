package bipotheking.net.duora.conta.web;

import bipotheking.net.duora.conta.CodigoSessao;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaIndisponivel;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.ExigenciaAdicionalDeSessao;
import bipotheking.net.duora.conta.RotasPublicas;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.CodigoWeb;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Negação por padrão em {@code /api/**}: fora de {@link RotasPublicas}, toda rota exige sessão
 * válida de conta disponível, inclusive rota inexistente. A conta da sessão fica num atributo da
 * requisição, que o {@link ContaAtualResolver} entrega ao handler.
 */
@Component
class ExigeSessao implements HandlerInterceptor {

  static final String ATRIBUTO_CONTA = ExigeSessao.class.getName() + ".conta";
  static final String ATRIBUTO_SESSAO = ExigeSessao.class.getName() + ".sessao";
  private static final String NAO_AUTENTICADO = "Entre para continuar.";
  private static final PathPattern PREFIXO_ADMIN =
      PathPatternParser.defaultInstance.parse("/api/admin/**");
  private static final PathPattern ROTA_ENTRADA_DE_TESTE =
      PathPatternParser.defaultInstance.parse("/api/teste/sessao");

  private final List<PathPattern> publicas =
      RotasPublicas.PADROES.stream().map(PathPatternParser.defaultInstance::parse).toList();
  private final SessaoDaRequisicao sessaoDaRequisicao;
  private final ContaIndisponivel contaIndisponivel;
  private final List<ExigenciaCompilada> exigenciasAdicionais;
  private final boolean testeHabilitado;

  ExigeSessao(
      SessaoDaRequisicao sessaoDaRequisicao,
      ContaIndisponivel contaIndisponivel,
      List<ExigenciaAdicionalDeSessao> exigenciasAdicionais) {
    this(sessaoDaRequisicao, contaIndisponivel, exigenciasAdicionais, false);
  }

  @Autowired
  ExigeSessao(
      SessaoDaRequisicao sessaoDaRequisicao,
      ContaIndisponivel contaIndisponivel,
      List<ExigenciaAdicionalDeSessao> exigenciasAdicionais,
      @Value("${duora.teste.habilitado:false}") boolean testeHabilitado) {
    this.sessaoDaRequisicao = sessaoDaRequisicao;
    this.contaIndisponivel = contaIndisponivel;
    this.exigenciasAdicionais =
        exigenciasAdicionais.stream()
            .map(exigencia ->
                new ExigenciaCompilada(
                    exigencia,
                    exigencia.padroesProtegidos().stream()
                        .map(PathPatternParser.defaultInstance::parse)
                        .toList()))
            .toList();
    this.testeHabilitado = testeHabilitado;
  }

  /**
   * Rota pública passa sem ler o cookie. A despachada assíncrona (o fim de um SSE) passa direto: a
   * sessão foi conferida no despacho inicial, e a resposta já saiu; conferir de novo depois de um
   * logout lançaria com a resposta commitada. As recusas saem pelo {@code TratamentoDeErros}; o
   * cookie expirado de uma sessão inválida já está na resposta quando a exceção sobe.
   */
  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (request.getDispatcherType() == DispatcherType.ASYNC || publica(request)) {
      return true;
    }
    PathContainer caminho =
        ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication();
    boolean adminCoberta =
        exigenciasAdicionais.stream().anyMatch(e -> e.casa(caminho) && e.cobreAdmin());
    if (PREFIXO_ADMIN.matches(caminho) && !adminCoberta) {
      // Falha fechada: ausência do provider administrativo nunca libera /api/admin/**.
      throw new ErroDeNegocio(CodigoWeb.ORIGEM_RECUSADA, "Acesso negado.");
    }
    SessaoAtiva sessao =
        sessaoDaRequisicao
            .ler(request, response)
            .orElseThrow(() -> new ErroDeNegocio(CodigoWeb.NAO_AUTENTICADO, NAO_AUTENTICADO));
    EstadoConta estado = sessao.estado();
    if (!estado.disponivel()) {
      throw contaIndisponivel.erro(sessao.conta(), estado);
    }
    if (!estado.cadastroConcluido() && exigeCadastroConcluido(handler)) {
      throw recusa(CodigoSessao.CADASTRO_INCOMPLETO);
    }
    for (ExigenciaCompilada exigencia : exigenciasAdicionais) {
      if (exigencia.casa(caminho)) {
        exigencia.exigencia().exigir(sessao);
      }
    }
    request.setAttribute(ATRIBUTO_CONTA, sessao.conta());
    request.setAttribute(ATRIBUTO_SESSAO, sessao);
    return true;
  }

  /**
   * Casa o caminho que o {@code DispatcherServlet} já analisou: o mesmo, decodificado e sem
   * parâmetros de segmento, que o handler mapping usa para achar o handler.
   */
  private boolean publica(HttpServletRequest request) {
    PathContainer caminho =
        ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication();
    if (testeHabilitado && ROTA_ENTRADA_DE_TESTE.matches(caminho)) {
      return true;
    }
    return publicas.stream().anyMatch(padrao -> padrao.matches(caminho));
  }

  /**
   * Só um handler que declara {@code @ContaAtual(cadastroConcluido = false)} aceita cadastro por
   * concluir; qualquer outro (rota inexistente incluída) exige o cadastro concluído.
   */
  private static boolean exigeCadastroConcluido(Object handler) {
    if (!(handler instanceof HandlerMethod metodo)) {
      return true;
    }
    return Arrays.stream(metodo.getMethodParameters())
        .map(parametro -> parametro.getParameterAnnotation(ContaAtual.class))
        .noneMatch(anotacao -> anotacao != null && !anotacao.cadastroConcluido());
  }

  static ErroDeNegocio recusa(CodigoSessao codigo) {
    return new ErroDeNegocio(codigo, codigo.mensagem());
  }

  private record ExigenciaCompilada(
      ExigenciaAdicionalDeSessao exigencia, List<PathPattern> padroes) {
    boolean casa(PathContainer caminho) {
      return padroes.stream().anyMatch(padrao -> padrao.matches(caminho));
    }

    boolean cobreAdmin() {
      return exigencia.padroesProtegidos().contains("/api/admin/**");
    }
  }
}
