package com.codetutor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling        // CommitWorker polls pending commits
@EnableResilientMethods  // @Retryable with exponential backoff on GitHub calls (R10)
public class CodeTutorApplication {

	public static void main(String[] args) {
		SpringApplication.run(CodeTutorApplication.class, args);
	}

}
