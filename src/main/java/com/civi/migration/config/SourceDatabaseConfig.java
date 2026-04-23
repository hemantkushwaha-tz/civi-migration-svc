package com.civi.migration.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for source databases (Microsoft SQL Server)
 * Supports two separate databases - one for DOCHEADER and one for DOCUMENTS
 */
@Configuration
@ConfigurationProperties(prefix = "source")
@Data
public class SourceDatabaseConfig {

    private DocHeaderDatabase docHeader;
    private DocumentsDatabase documents;

    @Data
    public static class DocHeaderDatabase {
        private String jdbcUrl;
        private String username;
        private String password;
        private String driverClassName = "com.microsoft.sqlserver.jdbc.SQLServerDriver";
    }

    @Data
    public static class DocumentsDatabase {
        private String jdbcUrl;
        private String username;
        private String password;
        private String driverClassName = "com.microsoft.sqlserver.jdbc.SQLServerDriver";
    }
}
