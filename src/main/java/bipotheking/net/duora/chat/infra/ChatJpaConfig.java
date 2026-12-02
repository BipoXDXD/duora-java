package bipotheking.net.duora.chat.infra;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Escaneia entidade e repositório JPA do módulo {@code chat} inclusive em contextos de teste. */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = MensagemEncontroEntity.class)
@EnableJpaRepositories(basePackageClasses = MensagemEncontroJpaRepository.class)
class ChatJpaConfig {}
