package com.civi.migration.model;

import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;

import java.util.List;

/**
 * Represents a group of documents that should be merged into a single PDF
 * Contains full binary data for all pages
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentGroup {

    private String taxId;
    private String taxYear;
    private String docDesc;
    private String docType;
    private Integer batchId;

    private List<Long> docIds;
    private List<DocumentPage> pages;
    
    private String groupKey;
    
    /**
     * Generate a unique group key for this document group
     */
    public String generateGroupKey() {
        this.groupKey = String.format("%s_%s_%s_%s_%d",
                taxId, taxYear, sanitize(docDesc), docType, batchId);
        return this.groupKey;
    }

    /**
     * Generate S3 key path with specified extension
     */
    public String generateS3KeyWithExtension(String extension) {
        String sanitizedDesc = sanitize(docDesc);
        String filename = String.format("%s_%s_%s_%s_%d.%s",
                taxId, taxYear, sanitizedDesc, docType, batchId, extension);
        return String.format("%s/%s/%s", taxId, taxYear, filename);
    }

    /**
     * Generate S3 key path with sequence number (for multiple files in same group)
     */
    public String generateS3KeyWithSequence(String extension, int sequenceNum) {
        String sanitizedDesc = sanitize(docDesc);
        String filename = String.format("%s_%s_%s_%s_%d_page%d.%s",
                taxId, taxYear, sanitizedDesc, docType, batchId, sequenceNum, extension);
        return String.format("%s/%s/%s", taxId, taxYear, filename);
    }

    /**
     * Generate S3 key path (default .pdf extension)
     */
    public String generateS3Key() {
        return generateS3KeyWithExtension("pdf");
    }

    private String sanitize(String input) {
        if (input == null) return "";
        return input.replaceAll("[\\s]+", "_")
                .replaceAll("[/\\\\:*?\"<>|]", "")
                .replaceAll("_+", "_");
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class DocumentPage {
        private Long docId;
        private Integer batchSeq;
        private byte[] content;
        private String fileType;
        private String fileExt;
    }
}
