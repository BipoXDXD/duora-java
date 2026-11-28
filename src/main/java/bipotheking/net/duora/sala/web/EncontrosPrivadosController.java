package bipotheking.net.duora.sala.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.ConvitePrivado;
import bipotheking.net.duora.sala.EncontroAberto;
import bipotheking.net.duora.sala.EncontrosPrivados;
import bipotheking.net.duora.sala.EscolhaDeCenario;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * O encontro privado por convite. O back devolve só o token do convite: o link ({@code
 * /convite#convite=}) é montado pelo front, e o token nunca vai para log, exceção ou URL.
 */
@RestController
@RequestMapping("/api/encontros/privados")
class EncontrosPrivadosController {

  private static final String CHAVE_DE_IDEMPOTENCIA = "Idempotency-Key";

  private final EncontrosPrivados privados;
  private final EscolhaDeCenario escolha;

  EncontrosPrivadosController(EncontrosPrivados privados, EscolhaDeCenario escolha) {
    this.privados = privados;
    this.escolha = escolha;
  }

  record CenarioJson(String id, String nome) {}

  record CenariosJson(List<CenarioJson> cenarios) {}

  /** {@code cenario} nulo sorteia um. */
  record CriacaoJson(@Nullable String cenario) {}

  /** Sem {@code toString} gerado, que imprimiria o convite. */
  record CriadoJson(String encontroId, String convite, String cenario) {

    @Override
    public String toString() {
      return "CriadoJson[encontroId=" + encontroId + ", convite=***, cenario=" + cenario + "]";
    }
  }

  /** Sem {@code toString} gerado, que imprimiria o convite. */
  record EntradaJson(@Nullable String convite) {

    @Override
    public String toString() {
      return "EntradaJson[***]";
    }
  }

  record EntrouJson(String encontroId, String cenario) {}

  /** Os cenários que o convite pode escolher, na ordem do catálogo. */
  @GetMapping("/cenarios")
  CenariosJson cenarios() {
    return new CenariosJson(
        escolha.sorteaveis().stream()
            .map(cenario -> new CenarioJson(cenario.id(), cenario.nome()))
            .toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  CriadoJson criar(
      @ContaAtual ContaId conta,
      @RequestBody CriacaoJson corpo,
      @RequestHeader(name = CHAVE_DE_IDEMPOTENCIA, required = false) @Nullable String chave) {
    ConvitePrivado criado = privados.criar(conta, Optional.ofNullable(corpo.cenario()), chave);
    return new CriadoJson(criado.encontroId(), criado.convite(), criado.cenarioId());
  }

  @PostMapping("/entrar")
  EntrouJson entrar(
      @ContaAtual ContaId conta,
      @RequestBody EntradaJson corpo,
      @RequestHeader(name = CHAVE_DE_IDEMPOTENCIA, required = false) @Nullable String chave) {
    String convite = corpo.convite();
    if (convite == null) {
      throw new ErroDeNegocio(CodigoWeb.CORPO_INVALIDO, "Falta um campo obrigatório.");
    }
    EncontroAberto aberto = privados.entrar(conta, convite, chave);
    return new EntrouJson(aberto.encontroId(), aberto.cenarioId());
  }
}
