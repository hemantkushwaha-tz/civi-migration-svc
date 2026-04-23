package com.civi.migration.model;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "document_store")
public class DocumentStore implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private UUID id;

    @Column(name = "fin_year")
    private Long finYear;

    @Column(name = "tenant_user_id", length = 50, nullable = false)
    private String tenantUserId;

    @Column(name = "source_type", length = 50, nullable = false)
    private String sourceType;

    @Column(name = "source_reference_id")
    private UUID sourceReferenceId;

    @Column(name = "original_file_name", length = 255)
    private String originalFileName;

    @Column(name = "s3_bucket_id", length = 255)
    private String s3BucketId;

    @Column(name = "s3_object_id", length = 1024)
    private String s3ObjectId;

    @Column(name = "s3_version_id", length = 100)
    private String s3VersionId;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(name = "checksum", length = 128)
    private String checksum;

    @Column(name = "withholding_id")
    private UUID withholdingId;

    @Column(name = "parent_document_id")
    private UUID parentDocumentId;

    @Column(name = "process_status", length = 50, nullable = false)
    private String processStatus = DocumentProcessStatus.PENDING.name();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "process_details", columnDefinition = "jsonb")
    private JsonNode processDetails;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @CreationTimestamp
    @Column(name = "creation_date", updatable = false)
    private LocalDateTime creationDate;

    @UpdateTimestamp
    @Column(name = "last_modified_date")
    private LocalDateTime lastModifiedDate;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "modified_by")
    private String modifiedBy;

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    @Column(name = "remarks")
    private String remarks;

    @Version
    private Integer version = 0;

    @NotNull
    @Column(name = "deletion_token", nullable = false)
    private String deletionToken = "N/A";

    public void setIsDeleted(boolean deleted) {
        if (deleted) {
            if (deletionToken == null || "N/A".equals(deletionToken)) {
                setDeletionToken(UUID.randomUUID().toString());
            }
            this.isDeleted = true;
        } else {
            this.isDeleted = false;
            this.deletionToken = "N/A";
        }
    }

    public void setIsActive(boolean isActive) {
        this.isActive = isActive;
    }

    @Getter
    @RequiredArgsConstructor
    public enum DocumentSourceType {
        W2("W2"), 
        W3("W3"), 
        PAYMENT("entryThroughPaymentSource"),
        INDIVIDUAL("individual"),
        BUSINESS("business"), 
        OTHER("other");
        
        private final String value;
    }

    @Getter
    @RequiredArgsConstructor
    public enum DocumentExtension {
        TXT(".txt"), 
        PDF(".pdf");
        
        private final String value;

        public static boolean isExtension(String fileName, DocumentExtension ext) {
            return fileName != null && fileName.endsWith(ext.getValue());
        }
    }
}

enum DocumentProcessStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    FAILED
}
