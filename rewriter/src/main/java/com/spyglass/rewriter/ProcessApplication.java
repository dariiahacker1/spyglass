package com.spyglass.rewriter;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ProcessApplication {
	public static void main(String[] args) {
		SpringApplication.run(ProcessApplication.class, args);
	}
}
