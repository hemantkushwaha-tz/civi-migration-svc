package com.civi.migration.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "pdf")
@Data
public class PdfConfig {

    private int imageDpi = 300;
    private float compressionQuality = 0.85f;
}
