package bipotheking.net.duora;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;

@SpringBootApplication
@EntityScan(
    basePackages = {
      "bipotheking.net.duora.chat.infra",
      "bipotheking.net.duora.moderacao.infra",
      "bipotheking.net.duora.conexao.infra",
      "bipotheking.net.duora.voz.infra"
    })
public class DuoraApplication {

  public static void main(String[] args) {
    SpringApplication.run(DuoraApplication.class, args);
  }
}
