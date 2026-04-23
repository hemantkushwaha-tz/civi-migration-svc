package com.civi.migration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class DocumentMigrationApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocumentMigrationApplication.class, args);
    }
}
