package com.apistation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ApiStationApplication {

	public static void main(String[] args) {
		SpringApplication.run(ApiStationApplication.class, args);
	}

}
