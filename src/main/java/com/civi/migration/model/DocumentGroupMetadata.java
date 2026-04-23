package com.civi.migration.model;

import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;

/**
 * Metadata for a document group (without binary data)
 * Used for batch processing to avoid memory issues
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentGroupMetadata {
    private String taxId;
    private String taxYear;
    private String docDesc;
    private String docType;
    private Integer batchId;
    private int documentCount;
}
