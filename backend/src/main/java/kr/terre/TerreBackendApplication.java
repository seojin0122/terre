package kr.terre;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TerreBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(TerreBackendApplication.class, args);
	}

}