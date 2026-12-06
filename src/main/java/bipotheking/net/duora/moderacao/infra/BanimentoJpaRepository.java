package bipotheking.net.duora.moderacao.infra;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface BanimentoJpaRepository extends JpaRepository<BanimentoEntity, UUID> {}
