package ru.Lyalin.CossakText;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CossakTextApplication {

	public static void main(String[] args) {
		SpringApplication.run(CossakTextApplication.class, args);
	}

}
