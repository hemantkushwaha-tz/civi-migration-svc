package com.civi.migration.service;

import com.civi.migration.config.MigrationConfig;
import com.civi.migration.config.SourceDatabaseConfig;
import com.civi.migration.model.DocumentGroup;
import com.civi.migration.model.DocumentGroupMetadata;
import com.civi.migration.model.DocumentMigration;
import com.civi.migration.repository.DocumentMigrationRepository;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Direct Migration Service - Fetches from source SQL Server and uploads directly to S3
 * WITHOUT storing intermediate data in local database
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DirectMigrationService {

    private final SourceDatabaseConfig sourceDatabaseConfig;
    private final PdfMergeService pdfMergeService;
    private final PdfConversionService pdfConversionService;
    private final S3UploadService s3UploadService;
    private final DocumentMigrationRepository migrationRepository;
    private final MigrationConfig migrationConfig;
    
    @Value("${s3.bucket-name}")
    private String s3BucketName;

    /**
     * Result of direct migration
     */
    @Data
    @Builder
    @AllArgsConstructor
    public static class DirectMigrationResult {
        private int totalGroups;
        private int successCount;
        private int failureCount;
        private long durationMs;
        private String status;
        private String errorMessage;

        public DirectMigrationResult() {
            this.status = "SUCCESS";
        }
    }

    /**
     * Execute direct migration from source databases to S3
     * 
     * @param taxYear Filter by tax year (optional)
     * @param limit Maximum number of groups to process (0 = unlimited)
     * @param skipExisting Skip groups already migrated
     * @return Migration result
     */
    public DirectMigrationResult executeDirectMigration(String taxYear, int limit, boolean skipExisting) {
        long startTime = System.currentTimeMillis();
        DirectMigrationResult result = new DirectMigrationResult();
        
        log.info("Starting DIRECT migration from source databases");
        log.info("Tax Year: {}, Limit: {}, Skip Existing: {}", 
                taxYear != null ? taxYear : "all", limit > 0 ? limit : "unlimited", skipExisting);
        
        try {
            // Create connections to source databases
            DataSource docHeaderDataSource = createDataSource(
                    sourceDatabaseConfig.getDocHeader().getJdbcUrl(),
                    sourceDatabaseConfig.getDocHeader().getUsername(),
                    sourceDatabaseConfig.getDocHeader().getPassword());
            JdbcTemplate docHeaderJdbc = new JdbcTemplate(docHeaderDataSource);
            
            DataSource documentsDataSource = createDataSource(
                    sourceDatabaseConfig.getDocuments().getJdbcUrl(),
                    sourceDatabaseConfig.getDocuments().getUsername(),
                    sourceDatabaseConfig.getDocuments().getPassword());
            JdbcTemplate documentsJdbc = new JdbcTemplate(documentsDataSource);
            
            // Test connections
            docHeaderJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCHEADER database successfully");
            
            documentsJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCUMENTS database successfully");
            
            // Fetch document group metadata from source
            List<DocumentGroupMetadata> groupsMetadata = fetchDocumentGroupsMetadata(
                    docHeaderJdbc, taxYear, limit);
            
            log.info("Found {} document groups in source databases", groupsMetadata.size());
            
            // Filter out already migrated if needed
            List<DocumentGroupMetadata> groupsToProcess = groupsMetadata;
            if (skipExisting) {
                groupsToProcess = groupsMetadata.stream()
                        .filter(metadata -> !isAlreadyMigrated(metadata))
                        .collect(Collectors.toList());
                log.info("Groups to process after filtering: {}", groupsToProcess.size());
            }
            
            result.setTotalGroups(groupsToProcess.size());
            
            // Process groups in batches
            int batchSize = migrationConfig.getBatchSize();
            int successCount = 0;
            int failureCount = 0;
            
            for (int i = 0; i < groupsToProcess.size(); i++) {
                DocumentGroupMetadata metadata = groupsToProcess.get(i);
                
                try {
                    // Load complete group from source
                    DocumentGroup group = loadDocumentGroupFromSource(
                            docHeaderJdbc, documentsJdbc, metadata);
                    
                    if (group == null || group.getPages().isEmpty()) {
                        log.warn("No data found for group: {}", formatGroupKey(metadata));
                        failureCount++;
                        continue;
                    }
                    
                    // Process and upload group
                    processAndUploadGroup(group);
                    successCount++;
                    
                    if ((i + 1) % 10 == 0 || (i + 1) == groupsToProcess.size()) {
                        log.info("Progress: {}/{} groups processed ({} success, {} failed)",
                                i + 1, groupsToProcess.size(), successCount, failureCount);
                    }
                    
                } catch (Exception e) {
                    failureCount++;
                    log.error("Failed to process group: {}", formatGroupKey(metadata), e);
                    saveMigrationFailure(metadata, e.getMessage());
                }
            }
            
            result.setSuccessCount(successCount);
            result.setFailureCount(failureCount);
            result.setDurationMs(System.currentTimeMillis() - startTime);
            result.setStatus("SUCCESS");
            
            log.info("Direct migration completed. Success: {}, Failed: {}, Duration: {} ms",
                    successCount, failureCount, result.getDurationMs());
            
        } catch (Exception e) {
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - startTime);
            log.error("Direct migration failed", e);
        }
        
        return result;
    }

    /**
     * Execute direct migration from source databases to S3 for specific TAXIDs
     * 
     * @param taxIds List of TAXIDs to process
     * @param limit Maximum number of groups to process (0 = unlimited)
     * @param skipExisting Skip groups already migrated
     * @return Migration result
     */
    public DirectMigrationResult executeDirectMigrationByTaxIds(List<String> taxIds, int limit, boolean skipExisting) {
        long startTime = System.currentTimeMillis();
        DirectMigrationResult result = new DirectMigrationResult();
        
        log.info("Starting DIRECT migration from source databases for {} TAXIDs", taxIds.size());
        log.info("TAXIDs: {}, Limit: {}, Skip Existing: {}", 
                taxIds, limit > 0 ? limit : "unlimited", skipExisting);
        
        if (taxIds == null || taxIds.isEmpty()) {
            result.setStatus("FAILED");
            result.setErrorMessage("TAXID list cannot be empty");
            result.setDurationMs(System.currentTimeMillis() - startTime);
            return result;
        }
        
        try {
            // Create connections to source databases
            DataSource docHeaderDataSource = createDataSource(
                    sourceDatabaseConfig.getDocHeader().getJdbcUrl(),
                    sourceDatabaseConfig.getDocHeader().getUsername(),
                    sourceDatabaseConfig.getDocHeader().getPassword());
            JdbcTemplate docHeaderJdbc = new JdbcTemplate(docHeaderDataSource);
            
            DataSource documentsDataSource = createDataSource(
                    sourceDatabaseConfig.getDocuments().getJdbcUrl(),
                    sourceDatabaseConfig.getDocuments().getUsername(),
                    sourceDatabaseConfig.getDocuments().getPassword());
            JdbcTemplate documentsJdbc = new JdbcTemplate(documentsDataSource);
            
            // Test connections
            docHeaderJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCHEADER database successfully");
            
            documentsJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCUMENTS database successfully");
            
            // Fetch document group metadata from source filtered by TAXIDs
            List<DocumentGroupMetadata> groupsMetadata = fetchDocumentGroupsMetadataByTaxIds(
                    docHeaderJdbc, taxIds, limit);
            
            log.info("Found {} document groups in source databases for specified TAXIDs", groupsMetadata.size());
            
            // Filter out already migrated if needed
            List<DocumentGroupMetadata> groupsToProcess = groupsMetadata;
            if (skipExisting) {
                groupsToProcess = groupsMetadata.stream()
                        .filter(metadata -> !isAlreadyMigrated(metadata))
                        .collect(Collectors.toList());
                log.info("Groups to process after filtering: {}", groupsToProcess.size());
            }
            
            result.setTotalGroups(groupsToProcess.size());
            
            // Process groups in batches
            int batchSize = migrationConfig.getBatchSize();
            int successCount = 0;
            int failureCount = 0;
            
            for (int i = 0; i < groupsToProcess.size(); i++) {
                DocumentGroupMetadata metadata = groupsToProcess.get(i);
                
                try {
                    // Load complete group from source
                    DocumentGroup group = loadDocumentGroupFromSource(
                            docHeaderJdbc, documentsJdbc, metadata);
                    
                    if (group == null || group.getPages().isEmpty()) {
                        log.warn("No data found for group: {}", formatGroupKey(metadata));
                        failureCount++;
                        continue;
                    }
                    
                    // Process and upload group
                    processAndUploadGroup(group);
                    successCount++;
                    
                    if ((i + 1) % 10 == 0 || (i + 1) == groupsToProcess.size()) {
                        log.info("Progress: {}/{} groups processed ({} success, {} failed)",
                                i + 1, groupsToProcess.size(), successCount, failureCount);
                    }
                    
                } catch (Exception e) {
                    failureCount++;
                    log.error("Failed to process group: {}", formatGroupKey(metadata), e);
                    saveMigrationFailure(metadata, e.getMessage());
                }
            }
            
            result.setSuccessCount(successCount);
            result.setFailureCount(failureCount);
            result.setDurationMs(System.currentTimeMillis() - startTime);
            result.setStatus("SUCCESS");
            
            log.info("Direct migration by TAXIDs completed. Success: {}, Failed: {}, Duration: {} ms",
                    successCount, failureCount, result.getDurationMs());
            
        } catch (Exception e) {
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - startTime);
            log.error("Direct migration by TAXIDs failed", e);
        }
        
        return result;
    }

    /**
     * Fetch document group metadata from source database
     */
    private List<DocumentGroupMetadata> fetchDocumentGroupsMetadata(
            JdbcTemplate docHeaderJdbc, String taxYear, int limit) {
        
        log.info("Fetching document group metadata from source");
        
        // Build SQL to get distinct groups
        StringBuilder sql = new StringBuilder(
                "SELECT ");
        if (limit > 0) {
            sql.append("TOP ").append(limit).append(" ");
        }
        sql.append("TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID, COUNT(*) AS DOC_COUNT ")
           .append("FROM DOCHEADER ");
        
        if (taxYear != null && !taxYear.trim().isEmpty()) {
            sql.append("WHERE TAXYEAR = '").append(taxYear).append("' ");
        }
        
        sql.append("GROUP BY TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID ")
           .append("ORDER BY TAXID, TAXYEAR, BATCHID");
        
        List<Map<String, Object>> rows = docHeaderJdbc.queryForList(sql.toString());
        
        List<DocumentGroupMetadata> groups = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            DocumentGroupMetadata metadata = DocumentGroupMetadata.builder()
                    .taxId((String) row.get("TAXID"))
                    .taxYear((String) row.get("TAXYEAR"))
                    .docDesc((String) row.get("DOCDESC"))
                    .docType((String) row.get("DOCTYPE"))
                    .batchId((Integer) row.get("BATCHID"))
                    .documentCount(((Number) row.get("DOC_COUNT")).intValue())
                    .build();
            groups.add(metadata);
        }
        
        return groups;
    }

    /**
     * Fetch document group metadata from source database filtered by TAXIDs
     */
    private List<DocumentGroupMetadata> fetchDocumentGroupsMetadataByTaxIds(
            JdbcTemplate docHeaderJdbc, List<String> taxIds, int limit) {
        
        log.info("Fetching document group metadata from source for {} TAXIDs", taxIds.size());
        
        // Build SQL to get distinct groups filtered by TAXIDs
        StringBuilder sql = new StringBuilder(
                "SELECT ");
        if (limit > 0) {
            sql.append("TOP ").append(limit).append(" ");
        }
        sql.append("TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID, COUNT(*) AS DOC_COUNT ")
           .append("FROM DOCHEADER ")
           .append("WHERE TAXID IN (");
        
        // Build IN clause with quoted tax IDs
        for (int i = 0; i < taxIds.size(); i++) {
            if (i > 0) sql.append(", ");
            sql.append("'").append(taxIds.get(i)).append("'");
        }
        sql.append(") ");
        
        sql.append("GROUP BY TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID ")
           .append("ORDER BY TAXID, TAXYEAR, BATCHID");
        
        log.info("Filtering by TAXIDs: {}", taxIds);
        
        List<Map<String, Object>> rows = docHeaderJdbc.queryForList(sql.toString());
        
        List<DocumentGroupMetadata> groups = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            DocumentGroupMetadata metadata = DocumentGroupMetadata.builder()
                    .taxId((String) row.get("TAXID"))
                    .taxYear((String) row.get("TAXYEAR"))
                    .docDesc((String) row.get("DOCDESC"))
                    .docType((String) row.get("DOCTYPE"))
                    .batchId((Integer) row.get("BATCHID"))
                    .documentCount(((Number) row.get("DOC_COUNT")).intValue())
                    .build();
            groups.add(metadata);
        }
        
        return groups;
    }

    /**
     * Load complete document group from source databases
     */
    private DocumentGroup loadDocumentGroupFromSource(
            JdbcTemplate docHeaderJdbc, JdbcTemplate documentsJdbc,
            DocumentGroupMetadata metadata) {
        
        log.debug("Loading group from source: {}", formatGroupKey(metadata));
        
        // Fetch headers for this group
        String headerSql = "SELECT DOCID, BATCHSEQ " +
                          "FROM DOCHEADER " +
                          "WHERE TAXID = ? AND TAXYEAR = ? AND DOCDESC = ? AND DOCTYPE = ? AND BATCHID = ? " +
                          "ORDER BY BATCHSEQ";
        
        List<Map<String, Object>> headerRows = docHeaderJdbc.queryForList(headerSql,
                metadata.getTaxId(), metadata.getTaxYear(), metadata.getDocDesc(),
                metadata.getDocType(), metadata.getBatchId());
        
        if (headerRows.isEmpty()) {
            return null;
        }
        
        // Fetch documents for this group
        List<Long> docIds = headerRows.stream()
                .map(row -> ((Number) row.get("DOCID")).longValue())
                .collect(Collectors.toList());
        
        // Build IN clause for SQL
        String inClause = docIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
        
        String docSql = "SELECT DOCID, DOCIMAGE, FILETYPE, FILEEXT " +
                       "FROM DOCUMENTS " +
                       "WHERE DOCID IN (" + inClause + ")";
        
        List<Map<String, Object>> docRows = documentsJdbc.queryForList(docSql);
        
        // Create map for quick lookup
        Map<Long, Map<String, Object>> docMap = new HashMap<>();
        for (Map<String, Object> docRow : docRows) {
            Long docId = ((Number) docRow.get("DOCID")).longValue();
            docMap.put(docId, docRow);
        }
        
        // Build document pages
        List<DocumentGroup.DocumentPage> pages = new ArrayList<>();
        for (Map<String, Object> headerRow : headerRows) {
            Long docId = ((Number) headerRow.get("DOCID")).longValue();
            Integer batchSeq = (Integer) headerRow.get("BATCHSEQ");
            
            Map<String, Object> docRow = docMap.get(docId);
            if (docRow != null) {
                byte[] content = (byte[]) docRow.get("DOCIMAGE");
                String fileType = (String) docRow.get("FILETYPE");
                String fileExt = (String) docRow.get("FILEEXT");
                
                if (content != null && content.length > 0) {
                    pages.add(DocumentGroup.DocumentPage.builder()
                            .docId(docId)
                            .batchSeq(batchSeq)
                            .content(content)
                            .fileType(fileType)
                            .fileExt(fileExt)
                            .build());
                }
            }
        }
        
        if (pages.isEmpty()) {
            return null;
        }
        
        DocumentGroup group = DocumentGroup.builder()
                .taxId(metadata.getTaxId())
                .taxYear(metadata.getTaxYear())
                .docDesc(metadata.getDocDesc())
                .docType(metadata.getDocType())
                .batchId(metadata.getBatchId())
                .docIds(docIds)
                .pages(pages)
                .build();
        
        group.generateGroupKey();
        return group;
    }

    /**
     * Process and upload a document group to S3
     */
    private void processAndUploadGroup(DocumentGroup group) throws Exception {
        long startTime = System.currentTimeMillis();
        
        log.info("Processing group: {} with {} pages", group.getGroupKey(), group.getPages().size());
        
        int pageCount = group.getPages().size();
        int documentCount = pageCount;
        
        // Use PdfMergeService to handle conversion and merging
        byte[] finalPdf = pdfMergeService.processAndMergeDocumentGroup(group);
        
        // Determine original file type
        Set<String> fileTypes = group.getPages().stream()
                .map(DocumentGroup.DocumentPage::getFileExt)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        String originalFileType = fileTypes.size() == 1 
                ? fileTypes.iterator().next() 
                : "MIXED";
        
        // Upload to S3
        String s3Key = group.generateS3Key();
        String s3Url = s3UploadService.uploadToS3(finalPdf, s3Key);
        
        long processingTimeMs = System.currentTimeMillis() - startTime;
        
        // Save migration record
        saveMigrationSuccess(group, s3Key, s3Url, finalPdf.length, 
                originalFileType, pageCount, documentCount, processingTimeMs);
        
        log.info("✓ Successfully migrated group: {} ({} pages, {} bytes, {} ms)",
                group.getGroupKey(), pageCount, finalPdf.length, processingTimeMs);
    }

    /**
     * Save successful migration record
     */
    @Transactional
    protected void saveMigrationSuccess(DocumentGroup group, String s3Key, String s3Url,
                                        long fileSize, String originalFileType,
                                        int pageCount, int documentCount, long processingTimeMs) {
        DocumentMigration migration = DocumentMigration.builder()
                .taxId(group.getTaxId())
                .taxYear(group.getTaxYear())
                .docDesc(group.getDocDesc())
                .docType(group.getDocType())
                .batchId(group.getBatchId())
                .sourceDocIds(group.getDocIds().stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(",")))
                .pageCount(pageCount)
                .documentCount(documentCount)
                .processingTimeMs(processingTimeMs)
                .s3Bucket(s3BucketName)
                .s3Key(s3Key)
                .s3Url(s3Url)
                .fileSizeBytes(fileSize)
                .originalFileType(originalFileType)
                .migrationStatus("COMPLETED")
                .createdDate(LocalDateTime.now())
                .createdBy("DIRECT_MIGRATION")
                .build();
        
        migrationRepository.save(migration);
    }

    /**
     * Save failed migration record
     */
    @Transactional
    protected void saveMigrationFailure(DocumentGroupMetadata metadata, String errorMessage) {
        DocumentMigration migration = DocumentMigration.builder()
                .taxId(metadata.getTaxId())
                .taxYear(metadata.getTaxYear())
                .docDesc(metadata.getDocDesc())
                .docType(metadata.getDocType())
                .batchId(metadata.getBatchId())
                .migrationStatus("FAILED")
                .errorMessage(errorMessage)
                .createdDate(LocalDateTime.now())
                .createdBy("DIRECT_MIGRATION")
                .build();
        
        migrationRepository.save(migration);
    }

    /**
     * Check if group is already migrated
     */
    private boolean isAlreadyMigrated(DocumentGroupMetadata metadata) {
        return migrationRepository.existsByGroupKeyAndStatus(
                metadata.getTaxId(), metadata.getTaxYear(), metadata.getDocDesc(),
                metadata.getDocType(), metadata.getBatchId(), "COMPLETED");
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
     * Create DataSource for SQL Server
     */
    private DataSource createDataSource(String jdbcUrl, String username, String password) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        dataSource.setUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        return dataSource;
    }
}
