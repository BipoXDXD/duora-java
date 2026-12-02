package bipotheking.net.duora.perfil;

import bipotheking.net.duora.conta.ContaId;
import java.time.Duration;

/**
 * Consulta se duas contas compartilham encontro ativo ou encerrado dentro da janela de privacidade
 * P3, permitindo que {@code perfil} decida acesso sem depender de {@code encontro}.
 */
public interface RelacaoParaFoto {

  boolean compartilhamEncontroAtivoOuRecente(ContaId quemVe, ContaId titular, Duration janela);
}
