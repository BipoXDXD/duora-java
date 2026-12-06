package bipotheking.net.duora.conexao;

import bipotheking.net.duora.notificacao.AdiarMensagemDaOutbox;
import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.PendenciaDoAviso;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.ResultadoDaTentativa;
import bipotheking.net.duora.push.infra.ManipuladorDeAvisoDeConversa;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Canal privado de teste via stdin e arquivos0600, sem rota HTTP/admin no produto. */
final class ControleDeAvisosDeTeste {
  private ControleDeAvisosDeTeste() {}

  static void iniciar(ConfigurableApplicationContext contexto, Path diretorioPrivado) {
    Thread.ofPlatform()
        .daemon(true)
        .name("controle-privado-e5")
        .start(() -> {
          var json = contexto.getBean(JsonMapper.class);
          try (var leitor =
              new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String linha; (linha = leitor.readLine()) != null; ) {
              JsonNode pedido = json.readTree(linha);
              UUID correlacao = UUID.fromString(pedido.get("id").asString());
              Properties resposta = new Properties();
              try {
                resposta.setProperty("json", json.writeValueAsString(executar(contexto, pedido)));
              } catch (AdiarMensagemDaOutbox adiar) {
                resposta.setProperty(
                    "json",
                    json.writeValueAsString(
                        Map.of("situacao", "ADIAR", "tentarApos", adiar.tentarApos())));
              } catch (RuntimeException erro) {
                // Nunca serializar argumentos, tokens, cookies, texto ou mensagem de exceção no
                // log.
                resposta.setProperty(
                    "json",
                    json.writeValueAsString(Map.of("falha", erro.getClass().getSimpleName())));
              }
              ArquivosDeConexao.gravar(
                  diretorioPrivado.resolve("controle-" + correlacao + ".properties"), resposta);
            }
          } catch (java.io.IOException erro) {
            throw new java.io.UncheckedIOException("Canal privado da fixture falhou", erro);
          }
        });
  }

  private static Object executar(ConfigurableApplicationContext contexto, JsonNode pedido) {
    var c = contexto.getBean(CoordenacaoDeAvisos.class);
    JsonNode args = pedido.get("args");
    return switch (pedido.get("operacao").asString()) {
      case "despachar" -> {
        contexto
            .getBean(bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox.class)
            .despacharAgora();
        yield Map.of("situacao", "CONCLUIDO");
      }
      case "claim" -> c.reivindicar(uuid(args, "intencao"));
      case "autorizar" -> c.autorizarDespacho(uuid(args, "intencao"), uuid(args, "token"));
      case "permissao" ->
          c.permissaoVigente(uuid(args, "intencao"), uuid(args, "token"), uuid(args, "tentativa"));
      case "concluir" ->
          c.concluirTentativa(
              uuid(args, "intencao"),
              uuid(args, "token"),
              uuid(args, "tentativa"),
              ResultadoDaTentativa.valueOf(args.get("resultado").asString()));
      case "processar" -> {
        contexto
            .getBean(ManipuladorDeAvisoDeConversa.class)
            .processar(new AvisoDeConversa.Carga(uuid(args, "intencao")), uuid(args, "outbox"));
        yield Map.of("situacao", "CONCLUIDO");
      }
      case "reservar-lembrete" -> {
        var pendencias = new ArrayList<PendenciaDoAviso>();
        for (JsonNode p : args.get("pendencias"))
          pendencias.add(new PendenciaDoAviso(uuid(p, "conexaoId"), p.get("id").asString()));
        var agora = c.agora();
        yield c.reservarLembrete(
            uuid(args, "destino"),
            pendencias,
            agora.atZone(ZoneId.of("America/Sao_Paulo")).toLocalDate(),
            agora);
      }
      default -> throw new IllegalArgumentException("Comando de teste não reconhecido");
    };
  }

  private static UUID uuid(JsonNode args, String nome) {
    return UUID.fromString(args.get(nome).asString());
  }
}
