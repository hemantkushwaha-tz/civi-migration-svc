package com.civi.migration.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;

@Entity
@Table(name = "DOCUMENT_MIGRATION")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentMigration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "MIGRATION_ID")
    private Long migrationId;

    @Column(name = "TAXID", length = 50, nullable = false)
    private String taxId;

    @Column(name = "TAXYEAR", length = 10)
    private String taxYear;

    @Column(name = "DOCDESC", length = 255)
    private String docDesc;

    @Column(name = "DOCTYPE", length = 10)
    private String docType;

    @Column(name = "BATCHID")
    private Integer batchId;

    @Column(name = "SOURCE_DOCIDS", length = 1000)
    private String sourceDocIds;

    @Column(name = "PAGE_COUNT")
    private Integer pageCount;

    @Column(name = "DOCUMENT_COUNT")
    private Integer documentCount;

    @Column(name = "PROCESSING_TIME_MS")
    private Long processingTimeMs;

    @Column(name = "S3_BUCKET", length = 255)
    private String s3Bucket;

    @Column(name = "S3_KEY", length = 500)
    private String s3Key;

    @Column(name = "S3_URL", length = 1000)
    private String s3Url;

    @Column(name = "FILE_SIZE_BYTES")
    private Long fileSizeBytes;

    @Column(name = "ORIGINAL_FILETYPE", length = 50)
    private String originalFileType;

    @Column(name = "MIGRATION_STATUS", length = 20)
    private String migrationStatus;

    @Column(name = "ERROR_MESSAGE", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "CREATED_DATE")
    private LocalDateTime createdDate;

    @Column(name = "CREATED_BY", length = 100)
    private String createdBy;

    @PrePersist
    protected void onCreate() {
        createdDate = LocalDateTime.now();
        if (createdBy == null) {
            createdBy = "SYSTEM";
        }
    }
}
