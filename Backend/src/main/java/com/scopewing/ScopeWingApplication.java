package com.scopewing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ScopeWingApplication {

    public static void main(String[] args) {
        SpringApplication.run(ScopeWingApplication.class, args);
    }
}
