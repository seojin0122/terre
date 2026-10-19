package kr.terre;

import jakarta.annotation.PostConstruct;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TerreBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(TerreBackendApplication.class, args);
	}

	/** 서버가 어디서 뜨든(개발 PC·IDE·컨테이너) 시각은 서울 기준으로 다뤄요. */
	@PostConstruct
	void setDefaultTimeZone() {
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
	}

}
