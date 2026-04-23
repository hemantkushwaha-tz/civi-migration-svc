package com.civi.migration.service;

import com.civi.migration.config.MigrationConfig;
import com.civi.migration.model.DocumentGroup;
import com.civi.migration.model.DocumentGroupMetadata;
import com.civi.migration.model.DocumentMigration;
import com.civi.migration.repository.DocumentMigrationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Main orchestrator service for document migration
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MigrationOrchestratorService {

    private final DocumentGroupingService documentGroupingService;
    private final PdfMergeService pdfMergeService;
    private final S3UploadService s3UploadService;
    private final DocumentMigrationRepository migrationRepository;
    private final MigrationConfig migrationConfig;

    /**
     * Execute the complete migration process with BATCH PROCESSING
     * Processes groups in batches to avoid memory issues
     * IMPORTANT: Batches by COMPLETE GROUPS, not individual records
     * NOTE: No @Transactional here - each save operation has its own transaction
     */
    public MigrationResult executeMigration(boolean skipExisting) {
        log.info("Starting document migration. Skip existing: {}", skipExisting);

        MigrationResult result = new MigrationResult();
        
        // Get all document group metadata (no binary data yet)
        List<DocumentGroupMetadata> allGroupsMetadata = 
                documentGroupingService.getAllDocumentGroupsMetadata();
        log.info("Total document groups to process: {}", allGroupsMetadata.size());

        // Filter out already migrated groups if skipExisting is true
        List<DocumentGroupMetadata> groupsToProcess = allGroupsMetadata;
        if (skipExisting) {
            groupsToProcess = allGroupsMetadata.stream()
                    .filter(metadata -> !isAlreadyMigrated(metadata))
                    .collect(Collectors.toList());
            log.info("Groups to process after filtering: {}", groupsToProcess.size());
        }

        result.setTotalGroups(groupsToProcess.size());

        // Process in batches (batching by GROUPS, not individual records)
        int batchSize = migrationConfig.getBatchSize();
        int totalBatches = (int) Math.ceil((double) groupsToProcess.size() / batchSize);
        
        log.info("Processing {} groups in {} batches (batch size: {})", 
                groupsToProcess.size(), totalBatches, batchSize);

        AtomicInteger processedCount = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        // Process each batch of GROUPS
        for (int batchNum = 0; batchNum < totalBatches; batchNum++) {
            int startIdx = batchNum * batchSize;
            int endIdx = Math.min(startIdx + batchSize, groupsToProcess.size());
            
            List<DocumentGroupMetadata> batchMetadata = 
                    groupsToProcess.subList(startIdx, endIdx);
            
            log.info("Processing batch {}/{} ({} groups)", 
                    batchNum + 1, totalBatches, batchMetadata.size());

            // Process each group in this batch
            for (DocumentGroupMetadata metadata : batchMetadata) {
                try {
                    // Load the COMPLETE group with all its data
                    DocumentGroup group = documentGroupingService.loadDocumentGroup(
                            metadata.getTaxId(), 
                            metadata.getTaxYear(), 
                            metadata.getDocDesc(), 
                            metadata.getDocType(), 
                            metadata.getBatchId());
                    
                    if (group == null) {
                        log.warn("Could not load group: {}", formatGroupKey(metadata));
                        failureCount.incrementAndGet();
                        continue;
                    }

                    // Process the complete group
                    processDocumentGroup(group);
                    successCount.incrementAndGet();
                    
                    int currentProgress = processedCount.incrementAndGet();
                    if (currentProgress % 10 == 0 || currentProgress == groupsToProcess.size()) {
                        log.info("Progress: {}/{} groups processed ({} success, {} failed)", 
                                currentProgress, groupsToProcess.size(), 
                                successCount.get(), failureCount.get());
                    }

                } catch (Exception e) {
                    failureCount.incrementAndGet();
                    log.error("Failed to process group: {}", formatGroupKey(metadata), e);
                    
                    // Save failure record
                    saveMigrationFailureFromMetadata(metadata, e.getMessage());
                }
            }
            
            log.info("Completed batch {}/{}. Progress: {}/{} groups", 
                    batchNum + 1, totalBatches, processedCount.get(), groupsToProcess.size());
        }

        result.setSuccessCount(successCount.get());
        result.setFailureCount(failureCount.get());
        
        log.info("Migration completed. Success: {}, Failed: {}, Total: {}", 
                successCount.get(), failureCount.get(), groupsToProcess.size());

        return result;
    }

    /**
     * Format group key for logging
     */
    private String formatGroupKey(DocumentGroupMetadata metadata) {
        return String.format("%s_%s_%s_%s_%d",
                metadata.getTaxId(), metadata.getTaxYear(), 
                metadata.getDocDesc(), metadata.getDocType(), 
                metadata.getBatchId());
    }

    /**
     * Process a single document group
     * Handles different scenarios: single TIF, multiple TIFs, single PDF, multiple PDFs
     */
    private void processDocumentGroup(DocumentGroup group) throws Exception {
        log.info("Processing document group: {} with {} pages", 
                group.getGroupKey(), group.getPages().size());

        int pageCount = group.getPages().size();
        
        // Analyze the group to determine processing strategy
        long tifCount = group.getPages().stream()
                .filter(p -> pdfMergeService.isTifImage(p.getContent()))
                .count();
        long pdfCount = group.getPages().stream()
                .filter(p -> pdfMergeService.isPdf(p.getContent()))
                .count();

        log.info("Group analysis: {} TIF files, {} PDF files, {} total pages", 
                tifCount, pdfCount, pageCount);

        // Debug: Log file signatures for unknown types
        if (tifCount == 0 && pdfCount == 0 && pageCount > 0) {
            for (DocumentGroup.DocumentPage page : group.getPages()) {
                byte[] content = page.getContent();
                if (content != null && content.length > 0) {
                    String signature = String.format("DOCID %d: First 8 bytes: %02X %02X %02X %02X %02X %02X %02X %02X",
                            page.getDocId(),
                            content.length > 0 ? content[0] : 0,
                            content.length > 1 ? content[1] : 0,
                            content.length > 2 ? content[2] : 0,
                            content.length > 3 ? content[3] : 0,
                            content.length > 4 ? content[4] : 0,
                            content.length > 5 ? content[5] : 0,
                            content.length > 6 ? content[6] : 0,
                            content.length > 7 ? content[7] : 0);
                    log.warn(signature);
                } else {
                    log.warn("DOCID {}: Content is null or empty", page.getDocId());
                }
            }
            throw new RuntimeException(
                String.format("Unknown file type combination in group %s. Expected TIF or PDF files. " +
                    "Group has %d pages but 0 TIF and 0 PDF files detected. " +
                    "Please check the binary data in DOCUMENTS table.",
                    group.getGroupKey(), pageCount));
        }

        // Scenario 1: Single TIF → Upload as TIF (no conversion)
        if (pageCount == 1 && tifCount == 1) {
            processSingleTif(group);
        }
        // Scenario 2: Multiple TIFs → Convert to PDF and merge
        else if (tifCount > 1 && pdfCount == 0) {
            processMultipleTifs(group);
        }
        // Scenario 3: Single PDF → Upload as PDF
        else if (pageCount == 1 && pdfCount == 1) {
            processSinglePdf(group);
        }
        // Scenario 4: Multiple PDFs → Upload each PDF separately
        else if (pdfCount > 1 && tifCount == 0) {
            processMultiplePdfs(group);
        }
        // Scenario 5: Mixed TIF+PDF → Convert TIFs, upload all separately
        else if (tifCount > 0 && pdfCount > 0) {
            processMixedFiles(group);
        }
        // Scenario 6: Single TIF in mixed count (edge case)
        else if (tifCount == 1 && pdfCount == 0 && pageCount > 1) {
            // This shouldn't happen but handle gracefully
            log.warn("Edge case: {} pages but only 1 TIF detected", pageCount);
            processMultipleTifs(group);
        }
        // Scenario 7: Single PDF in mixed count (edge case)
        else if (pdfCount == 1 && tifCount == 0 && pageCount > 1) {
            log.warn("Edge case: {} pages but only 1 PDF detected", pageCount);
            processSinglePdf(group);
        }
        else {
            throw new RuntimeException(
                String.format("Unhandled file type combination: %d pages, %d TIFs, %d PDFs in group %s",
                    pageCount, tifCount, pdfCount, group.getGroupKey()));
        }

        log.info("Successfully processed group: {}", group.getGroupKey());
    }

    /**
     * Process single TIF file - upload as TIF directly
     */
    private void processSingleTif(DocumentGroup group) throws Exception {
        log.info("Processing single TIF file - uploading as TIF");
        
        DocumentGroup.DocumentPage page = group.getPages().get(0);
        byte[] tifContent = page.getContent();
        
        // Generate S3 key with .tif extension
        String s3Key = group.generateS3KeyWithExtension("tif");
        
        // Upload to S3
        String s3Url = uploadToS3(tifContent, s3Key);
        
        // Save metadata
        saveMigrationSuccess(group, s3Key, s3Url, tifContent.length, 1);
    }

    /**
     * Process multiple TIF files - convert all to PDF and merge
     */
    private void processMultipleTifs(DocumentGroup group) throws Exception {
        log.info("Processing {} TIF files - converting to PDF and merging", group.getPages().size());
        
        // Convert and merge TIFs to PDF
        byte[] mergedPdf = pdfMergeService.processAndMergeDocumentGroup(group);
        
        // Validate PDF
        if (!pdfMergeService.validatePdf(mergedPdf)) {
            throw new RuntimeException("PDF validation failed");
        }
        
        // Generate S3 key with .pdf extension
        String s3Key = group.generateS3KeyWithExtension("pdf");
        
        // Upload to S3
        String s3Url = uploadToS3(mergedPdf, s3Key);
        
        // Get page count
        int pageCount = pdfMergeService.getPageCount(mergedPdf);
        
        // Save metadata
        saveMigrationSuccess(group, s3Key, s3Url, mergedPdf.length, pageCount);
    }

    /**
     * Process single PDF file - upload as PDF directly
     */
    private void processSinglePdf(DocumentGroup group) throws Exception {
        log.info("Processing single PDF file - uploading as PDF");
        
        DocumentGroup.DocumentPage page = group.getPages().get(0);
        byte[] pdfContent = page.getContent();
        
        // Validate PDF
        if (!pdfMergeService.validatePdf(pdfContent)) {
            throw new RuntimeException("PDF validation failed");
        }
        
        // Generate S3 key with .pdf extension
        String s3Key = group.generateS3KeyWithExtension("pdf");
        
        // Upload to S3
        String s3Url = uploadToS3(pdfContent, s3Key);
        
        // Get page count
        int pageCount = pdfMergeService.getPageCount(pdfContent);
        
        // Save metadata
        saveMigrationSuccess(group, s3Key, s3Url, pdfContent.length, pageCount);
    }

    /**
     * Process multiple PDF files - upload each separately (no merging)
     */
    private void processMultiplePdfs(DocumentGroup group) throws Exception {
        log.info("Processing {} PDF files - uploading each separately", group.getPages().size());
        
        int sequenceNum = 1;
        for (DocumentGroup.DocumentPage page : group.getPages()) {
            byte[] pdfContent = page.getContent();
            
            // Validate PDF
            if (!pdfMergeService.validatePdf(pdfContent)) {
                log.warn("Skipping invalid PDF for DOCID: {}", page.getDocId());
                continue;
            }
            
            // Generate unique S3 key for each PDF
            String s3Key = group.generateS3KeyWithSequence("pdf", sequenceNum);
            
            // Upload to S3
            String s3Url = uploadToS3(pdfContent, s3Key);
            
            // Get page count
            int pageCount = pdfMergeService.getPageCount(pdfContent);
            
            // Save metadata for this individual PDF
            saveMigrationSuccessForPage(group, page.getDocId(), s3Key, s3Url, 
                    pdfContent.length, pageCount);
            
            sequenceNum++;
        }
    }

    /**
     * Process mixed TIF+PDF files - convert TIFs to PDF, upload all separately
     */
    private void processMixedFiles(DocumentGroup group) throws Exception {
        log.info("Processing mixed TIF+PDF files - converting TIFs and uploading all separately");
        
        int sequenceNum = 1;
        for (DocumentGroup.DocumentPage page : group.getPages()) {
            byte[] content = page.getContent();
            byte[] finalContent;
            String extension;
            
            // Convert TIF to PDF if needed
            if (pdfMergeService.isTifImage(content)) {
                log.debug("Converting TIF to PDF for DOCID: {}", page.getDocId());
                finalContent = pdfMergeService.convertTifToPdf(content);
                extension = "pdf";
            } else {
                finalContent = content;
                extension = "pdf";
            }
            
            // Validate PDF
            if (!pdfMergeService.validatePdf(finalContent)) {
                log.warn("Skipping invalid document for DOCID: {}", page.getDocId());
                continue;
            }
            
            // Generate unique S3 key
            String s3Key = group.generateS3KeyWithSequence(extension, sequenceNum);
            
            // Upload to S3
            String s3Url = uploadToS3(finalContent, s3Key);
            
            // Get page count
            int pageCount = pdfMergeService.getPageCount(finalContent);
            
            // Save metadata
            saveMigrationSuccessForPage(group, page.getDocId(), s3Key, s3Url, 
                    finalContent.length, pageCount);
            
            sequenceNum++;
        }
    }

    /**
     * Upload file to S3 with dry-run support
     */
    private String uploadToS3(byte[] content, String s3Key) {
        if (migrationConfig.isDryRun()) {
            log.info("DRY RUN MODE: Would upload to S3 key: {}", s3Key);
            return "DRY_RUN_" + s3Key;
        } else {
            return s3UploadService.uploadToS3(content, s3Key);
        }
    }

    /**
     * Check if a group has already been migrated successfully (from metadata)
     */
    private boolean isAlreadyMigrated(DocumentGroupMetadata metadata) {
        return migrationRepository.existsByTaxIdAndTaxYearAndDocDescAndDocTypeAndBatchIdAndMigrationStatus(
                metadata.getTaxId(), metadata.getTaxYear(), metadata.getDocDesc(), 
                metadata.getDocType(), metadata.getBatchId(), "COMPLETED");
    }

    /**
     * Check if a group has already been migrated successfully (from full group)
     */
    private boolean isAlreadyMigrated(DocumentGroup group) {
        return migrationRepository.existsByTaxIdAndTaxYearAndDocDescAndDocTypeAndBatchIdAndMigrationStatus(
                group.getTaxId(), group.getTaxYear(), group.getDocDesc(), 
                group.getDocType(), group.getBatchId(), "COMPLETED");
    }

    /**
     * Save successful migration metadata (for complete group)
     * Each save has its own transaction to avoid rollback-only issues
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    private void saveMigrationSuccess(DocumentGroup group, String s3Key, String s3Url, 
                                       long fileSize, int pageCount) {
        
        String sourceDocIds = group.getDocIds().stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));

        String originalFileTypes = group.getPages().stream()
                .map(DocumentGroup.DocumentPage::getFileExt)
                .collect(Collectors.joining(","));

        DocumentMigration migration = DocumentMigration.builder()
                .taxId(group.getTaxId())
                .taxYear(group.getTaxYear())
                .docDesc(group.getDocDesc())
                .docType(group.getDocType())
                .batchId(group.getBatchId())
                .sourceDocIds(sourceDocIds)
                .pageCount(pageCount)
                .s3Bucket(s3UploadService.getBucketName())
                .s3Key(s3Key)
                .s3Url(s3Url)
                .fileSizeBytes(fileSize)
                .originalFileType(originalFileTypes)
                .migrationStatus("COMPLETED")
                .build();

        migrationRepository.save(migration);
    }

    /**
     * Save successful migration metadata (for individual page/document)
     * Each save has its own transaction to avoid rollback-only issues
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    private void saveMigrationSuccessForPage(DocumentGroup group, Long docId, String s3Key, 
                                             String s3Url, long fileSize, int pageCount) {
        
        DocumentMigration migration = DocumentMigration.builder()
                .taxId(group.getTaxId())
                .taxYear(group.getTaxYear())
                .docDesc(group.getDocDesc())
                .docType(group.getDocType())
                .batchId(group.getBatchId())
                .sourceDocIds(String.valueOf(docId))
                .pageCount(pageCount)
                .s3Bucket(s3UploadService.getBucketName())
                .s3Key(s3Key)
                .s3Url(s3Url)
                .fileSizeBytes(fileSize)
                .originalFileType(group.getPages().stream()
                        .filter(p -> p.getDocId().equals(docId))
                        .findFirst()
                        .map(DocumentGroup.DocumentPage::getFileExt)
                        .orElse("UNKNOWN"))
                .migrationStatus("COMPLETED")
                .build();

        migrationRepository.save(migration);
    }

    /**
     * Save failed migration record (from metadata)
     * Each save has its own transaction to avoid rollback-only issues
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    private void saveMigrationFailureFromMetadata(DocumentGroupMetadata metadata, String errorMessage) {
        try {
            DocumentMigration migration = DocumentMigration.builder()
                    .taxId(metadata.getTaxId())
                    .taxYear(metadata.getTaxYear())
                    .docDesc(metadata.getDocDesc())
                    .docType(metadata.getDocType())
                    .batchId(metadata.getBatchId())
                    .migrationStatus("FAILED")
                    .errorMessage(errorMessage)
                    .build();

            migrationRepository.save(migration);
        } catch (Exception e) {
            log.error("Failed to save migration failure record", e);
        }
    }

    /**
     * Save failed migration record (from full group)
     * Each save has its own transaction to avoid rollback-only issues
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    private void saveMigrationFailure(DocumentGroup group, String errorMessage) {
        try {
            DocumentMigration migration = DocumentMigration.builder()
                    .taxId(group.getTaxId())
                    .taxYear(group.getTaxYear())
                    .docDesc(group.getDocDesc())
                    .docType(group.getDocType())
                    .batchId(group.getBatchId())
                    .migrationStatus("FAILED")
                    .errorMessage(errorMessage)
                    .build();

            migrationRepository.save(migration);
        } catch (Exception e) {
            log.error("Failed to save migration failure record", e);
        }
    }

    /**
     * Migration result DTO
     */
    @lombok.Data
    public static class MigrationResult {
        private int totalGroups;
        private int successCount;
        private int failureCount;

        public double getSuccessRate() {
            return totalGroups > 0 ? (successCount * 100.0 / totalGroups) : 0;
        }
    }
}
