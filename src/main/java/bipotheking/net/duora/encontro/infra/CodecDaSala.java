package bipotheking.net.duora.encontro.infra;

import bipotheking.net.duora.encontro.RepositorioDeSalas.Conteudo;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Pessoa;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Registro;
import bipotheking.net.duora.encontro.infra.SnapshotSalaV1.AberturaV1;
import bipotheking.net.duora.encontro.infra.SnapshotSalaV1.EstadoV1;
import bipotheking.net.duora.encontro.infra.SnapshotSalaV1.SinalV1;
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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Valida o aggregate antes de devolver qualquer estado ao modelo. Erros nunca carregam a carga. */
@Component
final class CodecDaSala {

  static final int VERSAO = 1;

  private final JsonMapper json;
  private final CatalogoDeCenarios catalogo;

  CodecDaSala(JsonMapper json, CatalogoDeCenarios catalogo) {
    this.json = json;
    this.catalogo = catalogo;
  }

  String escrever(Conteudo conteudo) {
    try {
      Estado estado = conteudo.estado();
      Map<String, String> composicao = new HashMap<>();
      estado.composicao().lugares().forEach((peca, lugar) -> composicao.put(peca.id(), lugar.id()));
      AberturaV1 abertura =
          estado.fase() instanceof Fase.Montando montando
              ? montando.abertura().map(CodecDaSala::abertura).orElse(null)
              : null;
      Assento pedido =
          estado.fase() instanceof Fase.Revelado revelado
              ? revelado.pedidoDeAjuste().orElse(null)
              : null;
      SinalV1 sinal =
          estado
              .sinal()
              .map(s -> new SinalV1(s.peca().id(), s.deAssento(), s.destino().id(), s.expiraEm()))
              .orElse(null);
      return json.writeValueAsString(
          new SnapshotSalaV1(
              conteudo.participantes(),
              conteudo.reservado(),
              conteudo.reivindicados(),
              conteudo.ultimoContato(),
              new EstadoV1(
                  estado.fase().nome(),
                  estado.versao(),
                  composicao,
                  estado.prontos(),
                  sinal,
                  abertura,
                  pedido)));
    } catch (RuntimeException falha) {
      throw invalido();
    }
  }

  Conteudo ler(String carga, String cenarioId, int versao) {
    try {
      exigir(versao == VERSAO);
      Cenario cenario = catalogo.porId(cenarioId).orElseThrow();
      SnapshotSalaV1 snapshot = json.readValue(carga, SnapshotSalaV1.class);
      EstadoV1 e = Objects.requireNonNull(snapshot.estado());
      exigir(e.versao() >= 0);
      Map<Peca, Lugar> composicao = new HashMap<>();
      Set<Lugar> ocupados = new HashSet<>();
      e.composicao()
          .forEach((pecaId, lugarId) -> {
            Peca peca = cenario.peca(pecaId).orElseThrow();
            Lugar lugar = cenario.lugar(lugarId).orElseThrow();
            exigir(peca.aceita(lugar) && ocupados.add(lugar));
            composicao.put(peca, lugar);
          });
      Fase fase =
          switch (e.fase()) {
            case "AGUARDANDO_PAR" -> {
              exigir(e.abertura() == null && e.pedidoDeAjuste() == null);
              exigir(composicao.isEmpty() && e.prontos().isEmpty() && e.sinal() == null);
              yield new Fase.AguardandoPar();
            }
            case "MONTANDO" -> {
              exigir(e.pedidoDeAjuste() == null);
              yield new Fase.Montando(
                  Optional.ofNullable(e.abertura()).map(a -> abertura(a, cenario)));
            }
            case "REVELADO" -> {
              exigir(e.abertura() == null);
              exigir(e.prontos().equals(Set.of(Assento.A, Assento.B)));
              exigir(cenario.completa(new Composicao(composicao)));
              yield new Fase.Revelado(Optional.ofNullable(e.pedidoDeAjuste()));
            }
            default -> throw invalido();
          };
      Optional<Sinal> sinal =
          Optional.ofNullable(e.sinal())
              .map(s -> {
                Peca peca = cenario.peca(s.peca()).orElseThrow();
                Lugar lugar = cenario.lugar(s.destino()).orElseThrow();
                exigir(peca.aceita(lugar) && s.deAssento() == peca.dono().parceiro());
                return new Sinal(peca, s.deAssento(), lugar, s.expiraEm());
              });
      return new Conteudo(
          new Estado(fase, e.versao(), new Composicao(composicao), e.prontos(), sinal),
          snapshot.participantes(),
          snapshot.reservado(),
          snapshot.reivindicados(),
          snapshot.ultimoContato());
    } catch (RuntimeException falha) {
      throw invalido();
    }
  }

  void conferir(Registro registro, Map<Assento, UUID> contas) {
    try {
      exigir(Set.of("ANONIMA", "PAREADA", "PRIVADA").contains(registro.tipo()));
      exigir(registro.resumoConvite().matches("[a-f0-9]{64}"));
      if (registro.encerradaEm() != null) {
        exigir(registro.conteudo() == null && registro.convite() == null && contas.isEmpty());
        exigir(
            Set.of("SAIU", "CANCELADA", "EXPIROU", "CONTA_EXCLUIDA").contains(registro.motivo()));
        return;
      }
      Conteudo c = Objects.requireNonNull(registro.conteudo());
      Pessoa a = Objects.requireNonNull(c.participantes().get(Assento.A));
      c.participantes().forEach((assento, pessoa) -> exigir(pessoa.assento() == assento));
      c.participantes().values().forEach(CodecDaSala::pessoa);
      Pessoa reservado = c.reservado();
      if (reservado != null) {
        pessoa(reservado);
        exigir(reservado.assento() == Assento.B && reservado.conta() != null);
        Pessoa b = c.participantes().get(Assento.B);
        exigir(
            b == null
                || (Objects.equals(b.conta(), reservado.conta())
                    && b.apelido().equals(reservado.apelido())));
      }
      exigir(c.participantes().keySet().containsAll(c.reivindicados()));
      exigir(c.participantes().keySet().containsAll(c.ultimoContato().keySet()));
      exigir(c.ultimoContato().values().stream().allMatch(Objects::nonNull));
      exigir(
          (c.estado().fase() instanceof Fase.AguardandoPar)
              == !c.participantes().containsKey(Assento.B));
      Map<Assento, String> emitidos = new EnumMap<>(Assento.class);
      c.participantes()
          .forEach((assento, p) -> {
            if (!registro.deContas() || c.reivindicados().contains(assento)) {
              emitidos.put(assento, p.resumoToken());
            }
          });
      exigir(emitidos.equals(registro.assentosEmitidos()));
      exigir(contas.equals(contas(c)));
      boolean bSentado = c.participantes().containsKey(Assento.B);
      if (!registro.deContas()) {
        exigir(contas.isEmpty() && reservado == null && c.reivindicados().isEmpty());
        exigir(registro.ocupaVagaDesde() == null);
        exigir(bSentado == (registro.convite() == null));
        exigir(c.ultimoContato().keySet().equals(c.participantes().keySet()));
      } else {
        exigir(a.conta() != null);
        exigir(c.participantes().values().stream().allMatch(p -> p.conta() != null));
        exigir(bSentado == c.reivindicados().contains(Assento.B));
        exigir(c.ultimoContato().keySet().equals(c.reivindicados()));
        if ("PAREADA".equals(registro.tipo())) {
          exigir(
              reservado != null && registro.convite() == null && registro.ocupaVagaDesde() != null);
        } else {
          exigir((reservado == null) == (registro.convite() != null));
          exigir((reservado == null) == (registro.ocupaVagaDesde() == null));
          exigir(!bSentado || reservado != null);
        }
      }
      exigir(new HashSet<>(contas.values()).size() == contas.size());
      exigir(registro.motivo() == null);
    } catch (RuntimeException falha) {
      throw invalido();
    }
  }

  static Map<Assento, UUID> contas(Conteudo conteudo) {
    Map<Assento, UUID> contas = new EnumMap<>(Assento.class);
    conteudo
        .participantes()
        .forEach((assento, p) -> {
          if (p.conta() != null) {
            contas.put(assento, p.conta());
          }
        });
    if (conteudo.reservado() != null) {
      contas.put(Assento.B, conteudo.reservado().conta());
    }
    return contas;
  }

  private static void pessoa(Pessoa pessoa) {
    exigir(pessoa.apelidoCanonico());
    exigir(pessoa.resumoToken().matches("[a-f0-9]{64}"));
  }

  private static AberturaV1 abertura(Abertura abertura) {
    return new AberturaV1(
        abertura.iniciadaEm(),
        abertura.toques(),
        abertura.concluidaEm().orElse(null),
        abertura.acesa());
  }

  private static Abertura abertura(AberturaV1 abertura, Cenario cenario) {
    exigir(cenario.abertura().isPresent());
    exigir(abertura.toques().values().stream().allMatch(t -> !t.isBefore(abertura.iniciadaEm())));
    exigir(
        abertura.concluidaEm() == null || !abertura.concluidaEm().isBefore(abertura.iniciadaEm()));
    return new Abertura(
        abertura.iniciadaEm(),
        abertura.toques(),
        Optional.ofNullable(abertura.concluidaEm()),
        abertura.acesa());
  }

  private static void exigir(boolean condicao) {
    if (!condicao) {
      throw invalido();
    }
  }

  private static IllegalStateException invalido() {
    return new IllegalStateException("Estado persistido de sala inválido");
  }
}
