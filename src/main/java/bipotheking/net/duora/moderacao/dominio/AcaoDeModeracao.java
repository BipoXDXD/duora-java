package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.perfil.FotoId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Comandos administrativos selados executados atomicamente por {@code Moderacao.executar}. */
public sealed interface AcaoDeModeracao {

  record ConfirmarDenuncia(UUID denuncia, Optional<Nota> nota) implements AcaoDeModeracao {
    public ConfirmarDenuncia {
      Objects.requireNonNull(denuncia, "denuncia");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record DescartarDenuncia(UUID denuncia, Optional<Nota> nota) implements AcaoDeModeracao {
    public DescartarDenuncia {
      Objects.requireNonNull(denuncia, "denuncia");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record AprovarFoto(FotoId foto) implements AcaoDeModeracao {
    public AprovarFoto {
      Objects.requireNonNull(foto, "foto");
    }
  }

  record RecusarFoto(FotoId foto, Optional<Nota> nota) implements AcaoDeModeracao {
    public RecusarFoto {
      Objects.requireNonNull(foto, "foto");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record RecusarFotoEBanir(FotoId foto, Optional<Nota> nota) implements AcaoDeModeracao {
    public RecusarFotoEBanir {
      Objects.requireNonNull(foto, "foto");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record ManterBanimento(UUID recurso, Optional<Nota> nota) implements AcaoDeModeracao {
    public ManterBanimento {
      Objects.requireNonNull(recurso, "recurso");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record ReverterBanimento(UUID recurso, Optional<Nota> nota) implements AcaoDeModeracao {
    public ReverterBanimento {
      Objects.requireNonNull(recurso, "recurso");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record ResolverDenunciaPublica(UUID denunciaPublica, Optional<Nota> nota)
      implements AcaoDeModeracao {
    public ResolverDenunciaPublica {
      Objects.requireNonNull(denunciaPublica, "denunciaPublica");
      Objects.requireNonNull(nota, "nota");
    }
  }

  record AbrirCasoDeAbusoInfantil(
      UUID imagemId,
      OrigemCasoAbuso origem,
      Optional<ContaId> contaSuspeita,
      Optional<UUID> denunciaId)
      implements AcaoDeModeracao {
    public AbrirCasoDeAbusoInfantil {
      Objects.requireNonNull(imagemId, "imagemId");
      Objects.requireNonNull(origem, "origem");
      Objects.requireNonNull(contaSuspeita, "contaSuspeita");
      Objects.requireNonNull(denunciaId, "denunciaId");
    }
  }

  record RegistrarReporte(UUID caso, String protocolo) implements AcaoDeModeracao {
    public RegistrarReporte {
      Objects.requireNonNull(caso, "caso");
      Objects.requireNonNull(protocolo, "protocolo");
    }
  }

  record ApagarMaterial(UUID caso) implements AcaoDeModeracao {
    public ApagarMaterial {
      Objects.requireNonNull(caso, "caso");
    }
  }
}
