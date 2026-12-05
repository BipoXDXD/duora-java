package bipotheking.net.duora.conexao.web;

import bipotheking.net.duora.conexao.ConviteDaConexaoVisao;
import bipotheking.net.duora.conexao.ConviteNaConversa;
import bipotheking.net.duora.conexao.EntradaDoConviteDeConexao;
import bipotheking.net.duora.conexao.MensagemDaConexaoVisao;
import bipotheking.net.duora.conexao.ProximoPasso;
import bipotheking.net.duora.conexao.ProximoPassoVisao;
import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.sala.CodigoSala;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sugestão e convite exclusivo; o encontroId nunca substitui sessão e vínculo autorizados. */
@RestController
@RequestMapping("/api/conexoes/{id}")
class ProximoPassoController {

  private final ProximoPasso proximo;
  private final ConviteNaConversa convites;

  ProximoPassoController(ProximoPasso proximo, ConviteNaConversa convites) {
    this.proximo = proximo;
    this.convites = convites;
  }

  record CriarConviteJson(@Nullable String cenario) {}

  @GetMapping("/proximo-passo")
  ProximoPassoVisao proximo(@PathVariable UUID id, @ContaAtual SessaoAtiva sessao) {
    return proximo.consultar(id, sessao);
  }

  @PostMapping("/convites")
  @ResponseStatus(HttpStatus.CREATED)
  MensagemDaConexaoVisao criar(
      @PathVariable UUID id,
      @ContaAtual SessaoAtiva sessao,
      @RequestBody CriarConviteJson corpo,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave) {
    if (corpo.cenario() == null) {
      throw CodigoSala.CENARIO_INVALIDO.erro();
    }
    return convites.criar(id, sessao, corpo.cenario(), chave);
  }

  @GetMapping("/convites/{encontroId}")
  ConviteDaConexaoVisao consultar(
      @PathVariable UUID id, @PathVariable String encontroId, @ContaAtual SessaoAtiva sessao) {
    return convites.consultar(id, encontroId, sessao);
  }

  @PostMapping("/convites/{encontroId}/aceitar")
  EntradaDoConviteDeConexao aceitar(
      @PathVariable UUID id,
      @PathVariable String encontroId,
      @ContaAtual SessaoAtiva sessao,
      @RequestHeader(name = "Idempotency-Key", required = false) @Nullable String chave) {
    return convites.aceitar(id, sessao, encontroId, chave);
  }
}
