package bipotheking.net.duora.moderacao.infra;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Escaneia entidades e repositórios JPA de {@code moderacao} inclusive em contextos de teste. */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = BloqueioEntity.class)
@EnableJpaRepositories(basePackageClasses = BloqueioJpaRepository.class)
class ModeracaoJpaConfig {}
