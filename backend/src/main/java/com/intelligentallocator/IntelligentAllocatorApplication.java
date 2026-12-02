package com.intelligentallocator;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

// Accounts live in MySQL and are checked by JwtAuthFilter, so Spring Boot's throw-away in-memory login ("Using generated security password") is switched off.
@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
@EnableAsync
@EnableScheduling
public class IntelligentAllocatorApplication {
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));      // every timestamp in the database and the API is UTC
        SpringApplication.run(IntelligentAllocatorApplication.class, args);
    }
}
