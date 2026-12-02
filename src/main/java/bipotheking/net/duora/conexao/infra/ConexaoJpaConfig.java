package bipotheking.net.duora.conexao.infra;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Escaneia entidades e repositórios JPA de {@code conexao} inclusive em contextos de teste. */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = ConexaoEntity.class)
@EnableJpaRepositories(basePackageClasses = ConexaoJpaRepository.class)
class ConexaoJpaConfig {}
