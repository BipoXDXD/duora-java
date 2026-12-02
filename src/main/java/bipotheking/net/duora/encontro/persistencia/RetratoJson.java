package bipotheking.net.duora.encontro.persistencia;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RetratoGravado;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.encontro.RetratoGravado.PedidoDeEncerrarGravado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.encontro.dominio.MotivoEncerramento;
import bipotheking.net.duora.encontro.dominio.PedidoDeEncerrar;
import bipotheking.net.duora.encontro.dominio.RetratoDoEncontro;
import bipotheking.net.duora.game.Abertura;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Composicao;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Lugar;
import bipotheking.net.duora.game.Peca;
import bipotheking.net.duora.game.Sinal;
import bipotheking.net.duora.perfil.FotoId;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Formato novo da Task 3, independente de SnapshotSalaV1. Resolve apenas IDs do catálogo e não
 * serializa tipos Java arbitrários.
 */
@Component
public final class RetratoJson {
  private static final int FORMATO = 1;
  private final JsonMapper json;
  private final CatalogoDeCenarios catalogo;

  public RetratoJson(JsonMapper json, CatalogoDeCenarios catalogo) {
    // Tolerância local ao formato persistido; não afrouxa os corpos da API ou o codec V1.
    this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    this.catalogo = Objects.requireNonNull(catalogo);
  }

  public String escrever(RetratoGravado retrato) {
    try {
      conferir(retrato);
      Documento documento = documento(retrato);
      exigir(
          catalogo.todos().stream()
              .anyMatch(cenario -> representavel(documento.jogo(), retrato.jogo(), cenario)));
      return json.writeValueAsString(documento);
    } catch (RuntimeException erro) {
      throw invalido();
    }
  }

  private static boolean representavel(Jogo jogo, Estado original, Cenario cenario) {
    try {
      return lerJogo(jogo, cenario).equals(original);
    } catch (RuntimeException incompatibilidade) {
      return false;
    }
  }

  public RetratoGravado ler(String carga, String cenarioId) {
    try {
      JsonNode raiz = json.readTree(carga);
      conferirEstrutura(raiz);
      Documento doc = json.treeToValue(raiz, Documento.class);
      Cenario cenario = catalogo.porId(cenarioId).orElseThrow();
      Map<Assento, ParticipanteGravado> participantes = new EnumMap<>(Assento.class);
      for (Pessoa pessoa : doc.participantes()) {
        ParticipanteGravado participante =
            new ParticipanteGravado(
                pessoa.assento(),
                new ContaId(pessoa.conta()),
                pessoa.apelido(),
                Optional.ofNullable(pessoa.fotoEleita()).map(FotoId::new));
        exigir(participantes.putIfAbsent(participante.assento(), participante) == null);
      }
      RetratoGravado retrato =
          new RetratoGravado(
              doc.faseDoEncontro(),
              lerJogo(doc.jogo(), cenario),
              participantes,
              Optional.ofNullable(doc.pedidoDeEncerrar())
                  .map(pedido -> new PedidoDeEncerrarGravado(pedido.de(), pedido.em())),
              doc.consentimentoDeImagens(),
              Optional.ofNullable(doc.faseNativa()).map(RetratoJson::lerFaseNativa),
              Boolean.TRUE.equals(doc.avisoFinalEnviado()));
      conferir(retrato);
      return retrato;
    } catch (RuntimeException erro) {
      // Nem a carga nem a causa do parser devem escapar para logs ou respostas HTTP futuras.
      throw invalido();
    }
  }

  private static Documento documento(RetratoGravado retrato) {
    Estado estado = retrato.jogo();
    Map<String, String> composicao = new HashMap<>();
    estado.composicao().lugares().forEach((peca, lugar) -> composicao.put(peca.id(), lugar.id()));
    AberturaGravada abertura =
        estado.fase() instanceof Fase.Montando montando
            ? montando.abertura().map(RetratoJson::gravarAbertura).orElse(null)
            : null;
    Assento ajuste =
        estado.fase() instanceof Fase.Revelado revelado
            ? revelado.pedidoDeAjuste().orElse(null)
            : null;
    SinalGravado sinal =
        estado
            .sinal()
            .map(
                s -> new SinalGravado(s.peca().id(), s.deAssento(), s.destino().id(), s.expiraEm()))
            .orElse(null);
    List<Pessoa> participantes =
        retrato.participantes().values().stream()
            .sorted(java.util.Comparator.comparing(ParticipanteGravado::assento))
            .map(p ->
                new Pessoa(
                    p.assento(),
                    p.conta().valor(),
                    p.apelido(),
                    p.fotoEleita().map(FotoId::valor).orElse(null)))
            .toList();
    Pedido pedido = retrato.pedidoDeEncerrar().map(p -> new Pedido(p.de(), p.em())).orElse(null);
    FaseNativa faseNativa = retrato.faseNativa().map(RetratoJson::gravarFaseNativa).orElse(null);
    Boolean avisoFinalEnviado = retrato.avisoFinalEnviado() ? Boolean.TRUE : null;
    return new Documento(
        FORMATO,
        retrato.faseDoEncontro(),
        new Jogo(
            estado.fase().nome(),
            estado.versao(),
            composicao,
            estado.prontos(),
            sinal,
            abertura,
            ajuste),
        participantes,
        pedido,
        retrato.consentimentoDeImagens(),
        faseNativa,
        avisoFinalEnviado);
  }

  private static void conferirEstrutura(JsonNode raiz) {
    exigir(raiz != null && raiz.isObject());
    JsonNode formato = raiz.get("formato");
    exigir(
        formato != null
            && formato.isIntegralNumber()
            && formato.canConvertToInt()
            && formato.intValue() == FORMATO);
    texto(raiz, "faseDoEncontro");
    JsonNode jogo = raiz.get("jogo");
    exigir(jogo != null && jogo.isObject());
    texto(jogo, "fase");
    JsonNode versao = jogo.get("versao");
    exigir(
        versao != null
            && versao.isIntegralNumber()
            && versao.canConvertToLong()
            && versao.longValue() >= 0);
    assentos(jogo.get("prontos"));
    assentos(raiz.get("consentimentoDeImagens"));
    JsonNode composicao = jogo.get("composicao");
    exigir(composicao != null && composicao.isObject());
    for (JsonNode lugar : composicao) exigir(lugar.isString());
    JsonNode ajuste = jogo.get("pedidoDeAjuste");
    if (ajuste != null && !ajuste.isNull()) assento(ajuste);
    JsonNode sinal = jogo.get("sinal");
    if (sinal != null && !sinal.isNull()) {
      exigir(sinal.isObject());
      texto(sinal, "peca");
      texto(sinal, "destino");
      texto(sinal, "expiraEm");
      assento(sinal.get("deAssento"));
    }
    JsonNode abertura = jogo.get("abertura");
    if (abertura != null && !abertura.isNull()) {
      exigir(abertura.isObject());
      texto(abertura, "iniciadaEm");
      JsonNode acesa = abertura.get("acesa");
      exigir(acesa != null && acesa.isBoolean());
      JsonNode conclusao = abertura.get("concluidaEm");
      if (conclusao != null && !conclusao.isNull()) exigir(conclusao.isString());
      JsonNode toques = abertura.get("toques");
      exigir(toques != null && toques.isObject());
      exigir(Set.of("A", "B").containsAll(toques.propertyNames()));
      for (JsonNode toque : toques) exigir(toque.isString());
    }
    JsonNode pedido = raiz.get("pedidoDeEncerrar");
    if (pedido != null && !pedido.isNull()) {
      exigir(pedido.isObject());
      texto(pedido, "em");
      assento(pedido.get("de"));
    }
    JsonNode participantes = raiz.get("participantes");
    exigir(
        participantes != null
            && participantes.isArray()
            && participantes.size() >= 1
            && participantes.size() <= 2);
    for (JsonNode pessoa : participantes) {
      exigir(pessoa.isObject() && pessoa.has("fotoEleita"));
      JsonNode foto = pessoa.get("fotoEleita");
      exigir(foto.isNull() || foto.isString());
      texto(pessoa, "conta");
      texto(pessoa, "apelido");
      assento(pessoa.get("assento"));
    }
    JsonNode faseNativa = raiz.get("faseNativa");
    if (faseNativa != null && !faseNativa.isNull()) {
      conferirFaseNativa(faseNativa);
    }
    JsonNode avisoFinal = raiz.get("avisoFinalEnviado");
    if (avisoFinal != null && !avisoFinal.isNull()) {
      exigir(avisoFinal.isBoolean());
    }
  }

  private static void conferirFaseNativa(JsonNode fn) {
    exigir(fn.isObject());
    texto(fn, "tipo");
    switch (fn.get("tipo").asString()) {
      case "AGUARDANDO_CONVIDADO" -> texto(fn, "abertoEm");
      case "AGUARDANDO_PRESENCA" -> {
        texto(fn, "pareadoEm");
        assentos(fn.get("presentes"));
      }
      case "EM_ANDAMENTO" -> {
        texto(fn, "iniciadoEm");
        JsonNode pedido = fn.get("pedido");
        if (pedido != null && !pedido.isNull()) {
          exigir(pedido.isObject());
          texto(pedido, "em");
          assento(pedido.get("de"));
        }
      }
      case "ENCERRADO" -> {
        texto(fn, "motivo");
        texto(fn, "em");
        JsonNode quem = fn.get("quem");
        if (quem != null && !quem.isNull()) {
          assento(quem);
        }
      }
      default -> throw invalido();
    }
  }

  private static void texto(JsonNode objeto, String campo) {
    JsonNode valor = objeto.get(campo);
    exigir(valor != null && valor.isString());
  }

  private static void assento(JsonNode valor) {
    exigir(valor != null && valor.isString() && Set.of("A", "B").contains(valor.asString()));
  }

  private static void assentos(JsonNode valores) {
    exigir(valores != null && valores.isArray());
    for (JsonNode valor : valores) assento(valor);
  }

  private static Estado lerJogo(Jogo jogo, Cenario cenario) {
    Objects.requireNonNull(jogo);
    Map<Peca, Lugar> composicao = new HashMap<>();
    Set<Lugar> ocupados = new HashSet<>();
    jogo.composicao()
        .forEach((pecaId, lugarId) -> {
          Peca peca = cenario.peca(pecaId).orElseThrow();
          Lugar lugar = cenario.lugar(lugarId).orElseThrow();
          exigir(peca.aceita(lugar) && ocupados.add(lugar));
          composicao.put(peca, lugar);
        });
    Fase fase =
        switch (jogo.fase()) {
          case "AGUARDANDO_PAR" -> {
            exigir(jogo.abertura() == null && jogo.pedidoDeAjuste() == null);
            exigir(composicao.isEmpty() && jogo.prontos().isEmpty() && jogo.sinal() == null);
            yield new Fase.AguardandoPar();
          }
          case "MONTANDO" -> {
            exigir(jogo.pedidoDeAjuste() == null);
            yield new Fase.Montando(
                Optional.ofNullable(jogo.abertura()).map(RetratoJson::lerAbertura));
          }
          case "REVELADO" -> {
            exigir(jogo.abertura() == null && jogo.prontos().equals(Set.of(Assento.A, Assento.B)));
            exigir(cenario.completa(new Composicao(composicao)));
            yield new Fase.Revelado(Optional.ofNullable(jogo.pedidoDeAjuste()));
          }
          default -> throw invalido();
        };
    Optional<Sinal> sinal =
        Optional.ofNullable(jogo.sinal())
            .map(s -> {
              Peca peca = cenario.peca(s.peca()).orElseThrow();
              Lugar destino = cenario.lugar(s.destino()).orElseThrow();
              exigir(peca.aceita(destino) && s.deAssento() == peca.dono().parceiro());
              return new Sinal(peca, s.deAssento(), destino, s.expiraEm());
            });
    return new Estado(
        fase,
        Objects.requireNonNull(jogo.versao()),
        new Composicao(composicao),
        jogo.prontos(),
        sinal);
  }

  private static void conferir(RetratoGravado retrato) {
    exigir(!retrato.faseDoEncontro().isBlank());
    // A label é dado da Task 3. Não decide ativo/permissão nem certifica o futuro State da Task 4.
    exigir(retrato.jogo().versao() >= 0);
    exigir(retrato.participantes().containsKey(Assento.A) && retrato.participantes().size() <= 2);
    Set<ContaId> contas = new HashSet<>();
    retrato
        .participantes()
        .forEach((assento, pessoa) -> {
          exigir(assento == pessoa.assento() && contas.add(pessoa.conta()));
          exigir(!pessoa.apelido().isBlank() && pessoa.apelido().strip().equals(pessoa.apelido()));
          exigir(pessoa.apelido().codePoints().noneMatch(Character::isISOControl));
        });
    Set<Assento> assentos = retrato.participantes().keySet();
    exigir(assentos.containsAll(retrato.consentimentoDeImagens()));
    exigir(assentos.containsAll(retrato.jogo().prontos()));
    retrato.pedidoDeEncerrar().ifPresent(pedido -> exigir(assentos.contains(pedido.de())));
    retrato
        .jogo()
        .sinal()
        .ifPresent(s -> {
          exigir(assentos.contains(s.deAssento()) && assentos.contains(s.peca().dono()));
          exigir(s.peca().aceita(s.destino()) && s.deAssento() == s.peca().dono().parceiro());
        });
    Set<Lugar> ocupados = new HashSet<>();
    retrato
        .jogo()
        .composicao()
        .lugares()
        .forEach((peca, lugar) ->
            exigir(assentos.contains(peca.dono()) && peca.aceita(lugar) && ocupados.add(lugar)));
    if (retrato.jogo().fase() instanceof Fase.AguardandoPar) {
      exigir(
          retrato.jogo().composicao().lugares().isEmpty()
              && retrato.jogo().prontos().isEmpty()
              && retrato.jogo().sinal().isEmpty());
    } else {
      exigir(assentos.equals(Set.of(Assento.A, Assento.B)));
    }
    retrato
        .faseNativa()
        .ifPresent(fase ->
            new RetratoDoEncontro(
                fase, retrato.jogo(), retrato.participantes(), retrato.consentimentoDeImagens()));
  }

  private static FaseNativa gravarFaseNativa(FaseDoEncontro fase) {
    return switch (fase) {
      case AguardandoConvidado f ->
          new FaseNativa(
              "AGUARDANDO_CONVIDADO", f.abertoEm(), null, null, null, null, null, null, null);
      case AguardandoPresenca f ->
          new FaseNativa(
              "AGUARDANDO_PRESENCA",
              null,
              f.pareadoEm(),
              f.presentes(),
              null,
              null,
              null,
              null,
              null);
      case EmAndamento f ->
          new FaseNativa(
              "EM_ANDAMENTO",
              null,
              null,
              null,
              f.iniciadoEm(),
              f.pedido().map(p -> new Pedido(p.de(), p.em())).orElse(null),
              null,
              null,
              null);
      case Encerrado f ->
          new FaseNativa(
              "ENCERRADO",
              null,
              null,
              null,
              null,
              null,
              f.motivo().name(),
              f.em(),
              f.quem().orElse(null));
    };
  }

  private static FaseDoEncontro lerFaseNativa(FaseNativa fn) {
    return switch (fn.tipo()) {
      case "AGUARDANDO_CONVIDADO" -> new AguardandoConvidado(Objects.requireNonNull(fn.abertoEm()));
      case "AGUARDANDO_PRESENCA" ->
          new AguardandoPresenca(
              Objects.requireNonNull(fn.pareadoEm()), Objects.requireNonNull(fn.presentes()));
      case "EM_ANDAMENTO" ->
          new EmAndamento(
              Objects.requireNonNull(fn.iniciadoEm()),
              Optional.ofNullable(fn.pedido()).map(p -> new PedidoDeEncerrar(p.de(), p.em())));
      case "ENCERRADO" ->
          new Encerrado(
              MotivoEncerramento.valueOf(Objects.requireNonNull(fn.motivo())),
              Objects.requireNonNull(fn.em()),
              Optional.ofNullable(fn.quem()));
      default -> throw invalido();
    };
  }

  private static AberturaGravada gravarAbertura(Abertura a) {
    return new AberturaGravada(a.iniciadaEm(), a.toques(), a.concluidaEm().orElse(null), a.acesa());
  }

  private static Abertura lerAbertura(AberturaGravada a) {
    return new Abertura(
        a.iniciadaEm(),
        a.toques(),
        Optional.ofNullable(a.concluidaEm()),
        Objects.requireNonNull(a.acesa()));
  }

  private static void exigir(boolean condicao) {
    if (!condicao) throw invalido();
  }

  private static IllegalStateException invalido() {
    return new IllegalStateException("Retrato de encontro inválido.");
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  private record Documento(
      Integer formato,
      String faseDoEncontro,
      Jogo jogo,
      List<Pessoa> participantes,
      @Nullable Pedido pedidoDeEncerrar,
      Set<Assento> consentimentoDeImagens,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable FaseNativa faseNativa,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Boolean avisoFinalEnviado) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  private record FaseNativa(
      String tipo,
      @Nullable Instant abertoEm,
      @Nullable Instant pareadoEm,
      @Nullable Set<Assento> presentes,
      @Nullable Instant iniciadoEm,
      @Nullable Pedido pedido,
      @Nullable String motivo,
      @Nullable Instant em,
      @Nullable Assento quem) {}

  private record Jogo(
      String fase,
      Long versao,
      Map<String, String> composicao,
      Set<Assento> prontos,
      @Nullable SinalGravado sinal,
      @Nullable AberturaGravada abertura,
      @Nullable Assento pedidoDeAjuste) {}

  @JsonInclude(JsonInclude.Include.ALWAYS)
  private record Pessoa(Assento assento, UUID conta, String apelido, @Nullable UUID fotoEleita) {}

  private record Pedido(Assento de, Instant em) {}

  private record SinalGravado(String peca, Assento deAssento, String destino, Instant expiraEm) {}

  private record AberturaGravada(
      Instant iniciadaEm,
      Map<Assento, Instant> toques,
      @Nullable Instant concluidaEm,
      Boolean acesa) {}
}
