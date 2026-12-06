package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Set;

/**
 * SPI implementada pelos módulos donos de contexto para capturar exclusivamente o conteúdo
 * produzido pela pessoa denunciada no momento da denúncia.
 */
public interface ConteudoDenunciado {

  Set<TipoDeContextoDenuncia> tipos();

  ConteudoParaRevisao capturar(ContextoDenuncia contexto, ContaId denunciado);
}
