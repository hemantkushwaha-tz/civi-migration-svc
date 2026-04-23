package com.civi.migration.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "migration")
@Data
public class MigrationConfig {

    private int batchSize = 100;
    private boolean enableParallelProcessing = true;
    private int maxThreads = 10;
    private String tempDir = System.getProperty("java.io.tmpdir") + "/migration";
    private boolean dryRun = false;
}
