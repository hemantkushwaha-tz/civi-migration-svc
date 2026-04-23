package com.civi.migration.service;

import com.civi.migration.config.SourceDatabaseConfig;
import com.civi.migration.model.DocHeader;
import com.civi.migration.model.Document;
import com.civi.migration.repository.DocHeaderRepository;
import com.civi.migration.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/**
 * Service to import data from external source databases (Microsoft SQL Server)
 * Supports two separate databases - one for DOCHEADER and one for DOCUMENTS
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SourceDataImportService {

    private final DocHeaderRepository docHeaderRepository;
    private final DocumentRepository documentRepository;
    private final SourceDatabaseConfig sourceDatabaseConfig;

    /**
     * Import result statistics
     */
    public static class ImportResult {
        private int docHeadersImported;
        private int documentsImported;
        private int docHeadersSkipped;
        private int documentsSkipped;
        private long durationMs;
        private String status;
        private String errorMessage;

        public int getDocHeadersImported() { return docHeadersImported; }
        public void setDocHeadersImported(int docHeadersImported) { this.docHeadersImported = docHeadersImported; }
        
        public int getDocumentsImported() { return documentsImported; }
        public void setDocumentsImported(int documentsImported) { this.documentsImported = documentsImported; }
        
        public int getDocHeadersSkipped() { return docHeadersSkipped; }
        public void setDocHeadersSkipped(int docHeadersSkipped) { this.docHeadersSkipped = docHeadersSkipped; }
        
        public int getDocumentsSkipped() { return documentsSkipped; }
        public void setDocumentsSkipped(int documentsSkipped) { this.documentsSkipped = documentsSkipped; }
        
        public long getDurationMs() { return durationMs; }
        public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
        
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        
        public String getErrorMessage() { return errorMessage; }
        public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    }

    /**
     * Import data from configured source databases (application.yml)
     * Uses the configuration from SourceDatabaseConfig
     *
     * @param limit Maximum number of records to import (0 = no limit)
     * @param skipExisting Skip records that already exist in local database
     * @param taxYear Filter by tax year (e.g., "2017"). Pass null to import all years.
     * @return Import statistics
     */
    @Transactional
    public ImportResult importFromConfiguredSources(int limit, boolean skipExisting, String taxYear) {
        
        log.info("Using configured source databases from application.yml");
        if (taxYear != null) {
            log.info("Filtering by tax year: {}", taxYear);
        }
        
        return importFromDualSources(
            sourceDatabaseConfig.getDocHeader().getJdbcUrl(),
            sourceDatabaseConfig.getDocHeader().getUsername(),
            sourceDatabaseConfig.getDocHeader().getPassword(),
            sourceDatabaseConfig.getDocuments().getJdbcUrl(),
            sourceDatabaseConfig.getDocuments().getUsername(),
            sourceDatabaseConfig.getDocuments().getPassword(),
            limit,
            skipExisting,
            taxYear
        );
    }

    /**
     * Import data by TAXID(s) from configured source databases
     *
     * @param taxIds List of TAXIDs to filter by
     * @param limit Maximum number of records to import (0 = no limit)
     * @param skipExisting Skip records that already exist in local database
     * @return Import statistics
     */
    @Transactional
    public ImportResult importByTaxIds(List<String> taxIds, int limit, boolean skipExisting) {
        
        ImportResult result = new ImportResult();
        long startTime = System.currentTimeMillis();
        
        log.info("Starting import by {} TAXID(s)", taxIds != null ? taxIds.size() : 0);
        log.info("Using configured source databases from application.yml");
        
        if (taxIds == null || taxIds.isEmpty()) {
            result.setStatus("FAILED");
            result.setErrorMessage("TAXID list cannot be null or empty");
            log.error("At least one TAXID is required");
            return result;
        }
        
        try {
            // Create connections to both source databases
            DataSource docHeaderDataSource = createDataSource(
                    sourceDatabaseConfig.getDocHeader().getJdbcUrl(),
                    sourceDatabaseConfig.getDocHeader().getUsername(),
                    sourceDatabaseConfig.getDocHeader().getPassword()
            );
            JdbcTemplate docHeaderJdbc = new JdbcTemplate(docHeaderDataSource);
            
            DataSource documentsDataSource = createDataSource(
                    sourceDatabaseConfig.getDocuments().getJdbcUrl(),
                    sourceDatabaseConfig.getDocuments().getUsername(),
                    sourceDatabaseConfig.getDocuments().getPassword()
            );
            JdbcTemplate documentsJdbc = new JdbcTemplate(documentsDataSource);
            
            // Import DOCHEADER records filtered by TAXID(s)
            importDocHeadersByTaxIds(docHeaderJdbc, taxIds, limit, skipExisting, result);
            
            // Import DOCUMENTS records for those TAXIDs
            importDocumentsByTaxIds(documentsJdbc, taxIds, limit, skipExisting, result);
            
            result.setStatus("SUCCESS");
            log.info("Import completed successfully");
            
        } catch (Exception e) {
            log.error("Import failed", e);
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
        } finally {
            result.setDurationMs(System.currentTimeMillis() - startTime);
        }
        
        return result;
    }

    /**
     * Import data from two separate source databases
     *
     * @param docHeaderJdbcUrl DOCHEADER database JDBC URL
     * @param docHeaderUsername DOCHEADER database username
     * @param docHeaderPassword DOCHEADER database password
     * @param documentsJdbcUrl DOCUMENTS database JDBC URL
     * @param documentsUsername DOCUMENTS database username
     * @param documentsPassword DOCUMENTS database password
     * @param limit Maximum number of records to import (0 = no limit)
     * @param skipExisting Skip records that already exist in local database
     * @param taxYear Filter by tax year (e.g., "2017"). Pass null to import all years.
     * @return Import statistics
     */
    @Transactional
    public ImportResult importFromDualSources(
            String docHeaderJdbcUrl, String docHeaderUsername, String docHeaderPassword,
            String documentsJdbcUrl, String documentsUsername, String documentsPassword,
            int limit, boolean skipExisting, String taxYear) {
        
        ImportResult result = new ImportResult();
        long startTime = System.currentTimeMillis();
        
        log.info("Starting import from dual source databases");
        log.info("DOCHEADER DB: {}", docHeaderJdbcUrl);
        log.info("DOCUMENTS DB: {}", documentsJdbcUrl);
        log.info("Limit: {}, Skip existing: {}, Tax Year: {}", 
                limit > 0 ? limit : "unlimited", skipExisting, taxYear != null ? taxYear : "all");
        
        try {
            // Create connections to both source databases
            DataSource docHeaderDataSource = createDataSource(docHeaderJdbcUrl, docHeaderUsername, docHeaderPassword);
            JdbcTemplate docHeaderJdbc = new JdbcTemplate(docHeaderDataSource);
            
            DataSource documentsDataSource = createDataSource(documentsJdbcUrl, documentsUsername, documentsPassword);
            JdbcTemplate documentsJdbc = new JdbcTemplate(documentsDataSource);
            
            // Test connections
            docHeaderJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCHEADER database successfully");
            
            documentsJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCUMENTS database successfully");
            
            // Import DOCHEADER records
            importDocHeaders(docHeaderJdbc, limit, skipExisting, taxYear, result);
            
            // Import DOCUMENTS records
            importDocuments(documentsJdbc, limit, skipExisting, taxYear, result);
            
            result.setStatus("SUCCESS");
            result.setDurationMs(System.currentTimeMillis() - startTime);
            
            log.info("Import completed successfully: {} headers, {} documents imported in {} ms",
                    result.getDocHeadersImported(), result.getDocumentsImported(), result.getDurationMs());
            
        } catch (Exception e) {
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - startTime);
            log.error("Import failed", e);
        }
        
        return result;
    }

    /**
     * Import data from external source database (single database - legacy method)
     *
     * @param jdbcUrl Source database JDBC URL (e.g., jdbc:sqlserver://host:port;databaseName=mydb)
     * @param username Database username
     * @param password Database password
     * @param limit Maximum number of records to import (0 = no limit)
     * @param skipExisting Skip records that already exist in local database
     * @return Import statistics
     */
    @Transactional
    public ImportResult importFromSource(String jdbcUrl, String username, String password, 
                                         int limit, boolean skipExisting) {
        
        ImportResult result = new ImportResult();
        long startTime = System.currentTimeMillis();
        
        log.info("Starting import from single source database: {}", jdbcUrl);
        log.info("Limit: {}, Skip existing: {}", limit > 0 ? limit : "unlimited", skipExisting);
        
        try {
            // Create connection to source database
            DataSource sourceDataSource = createDataSource(jdbcUrl, username, password);
            JdbcTemplate sourceJdbc = new JdbcTemplate(sourceDataSource);
            
            // Test connection
            sourceJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to source database successfully");
            
            // Import DOCHEADER records (no tax year filter for legacy method)
            importDocHeaders(sourceJdbc, limit, skipExisting, null, result);
            
            // Import DOCUMENTS records (no tax year filter for legacy method)
            importDocuments(sourceJdbc, limit, skipExisting, null, result);
            
            result.setStatus("SUCCESS");
            result.setDurationMs(System.currentTimeMillis() - startTime);
            
            log.info("Import completed successfully: {} headers, {} documents imported in {} ms",
                    result.getDocHeadersImported(), result.getDocumentsImported(), result.getDurationMs());
            
        } catch (Exception e) {
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - startTime);
            log.error("Import failed", e);
        }
        
        return result;
    }

    /**
     * Import DOCHEADER records from source
     * 
     * @param taxYear Filter by tax year. Pass null to import all years.
     */
    private void importDocHeaders(JdbcTemplate sourceJdbc, int limit, boolean skipExisting, 
                                  String taxYear, ImportResult result) {
        log.info("Importing DOCHEADER records...");
        
        // Build SQL with optional tax year filter
        StringBuilder sql = new StringBuilder("SELECT ");
        if (limit > 0) {
            sql.append("TOP ").append(limit).append(" ");
        }
        sql.append("DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, ")
           .append("DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS ")
           .append("FROM DOCHEADER");
        
        // Add tax year filter if provided
        if (taxYear != null && !taxYear.trim().isEmpty()) {
            sql.append(" WHERE TAXYEAR = '").append(taxYear).append("'");
            log.info("Filtering by tax year: {}", taxYear);
        }
        
        List<Map<String, Object>> rows = sourceJdbc.queryForList(sql.toString());
        
        log.info("Found {} DOCHEADER records in source", rows.size());
        
        int imported = 0;
        int skipped = 0;
        
        for (Map<String, Object> row : rows) {
            Number docIdNum = (Number) row.get("DOCID");
            Long docId = docIdNum.longValue();
            
            if (skipExisting && docHeaderRepository.existsById(docId)) {
                skipped++;
                continue;
            }
            
            DocHeader header = new DocHeader();
            header.setDocId(docId);
            header.setDocDb((Integer) row.get("DOCDB"));
            header.setTaxId((String) row.get("TAXID"));
            header.setTaxYear((String) row.get("TAXYEAR"));
            header.setCityId((Integer) row.get("CITYID"));
            header.setBatchId((Integer) row.get("BATCHID"));
            header.setBatchSeq((Integer) row.get("BATCHSEQ"));
            
            // Convert Timestamp to LocalDateTime
            java.sql.Timestamp timestamp = (java.sql.Timestamp) row.get("DOCDATE");
            header.setDocDate(timestamp != null ? timestamp.toLocalDateTime() : null);
            
            header.setDocDesc((String) row.get("DOCDESC"));
            header.setDocType((String) row.get("DOCTYPE"));
            header.setFilename((String) row.get("FILENAME"));
            header.setFileType((String) row.get("FILETYPE"));
            header.setComment((String) row.get("COMMENT"));
            header.setFileExt((String) row.get("FILEEXT"));
            header.setDocStatus((String) row.get("DOCSTATUS"));
            
            docHeaderRepository.save(header);
            imported++;
            
            if (imported % 100 == 0) {
                log.info("Imported {} DOCHEADER records...", imported);
            }
        }
        
        result.setDocHeadersImported(imported);
        result.setDocHeadersSkipped(skipped);
        
        log.info("✓ DOCHEADER import complete: {} imported, {} skipped", imported, skipped);
    }

    /**
     * Import DOCHEADER records filtered by TAXID(s)
     * 
     * @param taxIds List of TAXIDs to filter by
     */
    private void importDocHeadersByTaxIds(JdbcTemplate sourceJdbc, List<String> taxIds, int limit, 
                                          boolean skipExisting, ImportResult result) {
        log.info("Importing DOCHEADER records for {} TAXID(s)...", taxIds.size());
        
        // Build SQL with TAXID IN clause
        StringBuilder sql = new StringBuilder("SELECT ");
        if (limit > 0) {
            sql.append("TOP ").append(limit).append(" ");
        }
        sql.append("DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, ")
           .append("DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS ")
           .append("FROM DOCHEADER WHERE TAXID IN (");
        
        // Build IN clause with quoted tax IDs
        for (int i = 0; i < taxIds.size(); i++) {
            if (i > 0) sql.append(", ");
            sql.append("'").append(taxIds.get(i)).append("'");
        }
        sql.append(")");
        
        log.info("Filtering by TAXIDs: {}", taxIds);
        
        List<Map<String, Object>> rows = sourceJdbc.queryForList(sql.toString());
        
        log.info("Found {} DOCHEADER records in source", rows.size());
        
        int imported = 0;
        int skipped = 0;
        
        for (Map<String, Object> row : rows) {
            Number docIdNum = (Number) row.get("DOCID");
            Long docId = docIdNum.longValue();
            
            if (skipExisting && docHeaderRepository.existsById(docId)) {
                skipped++;
                continue;
            }
            
            DocHeader header = new DocHeader();
            header.setDocId(docId);
            header.setDocDb((Integer) row.get("DOCDB"));
            header.setTaxId((String) row.get("TAXID"));
            header.setTaxYear((String) row.get("TAXYEAR"));
            header.setCityId((Integer) row.get("CITYID"));
            header.setBatchId((Integer) row.get("BATCHID"));
            header.setBatchSeq((Integer) row.get("BATCHSEQ"));
            
            // Convert Timestamp to LocalDateTime
            java.sql.Timestamp timestamp = (java.sql.Timestamp) row.get("DOCDATE");
            header.setDocDate(timestamp != null ? timestamp.toLocalDateTime() : null);
            
            header.setDocDesc((String) row.get("DOCDESC"));
            header.setDocType((String) row.get("DOCTYPE"));
            header.setFilename((String) row.get("FILENAME"));
            header.setFileType((String) row.get("FILETYPE"));
            header.setComment((String) row.get("COMMENT"));
            header.setFileExt((String) row.get("FILEEXT"));
            header.setDocStatus((String) row.get("DOCSTATUS"));
            
            docHeaderRepository.save(header);
            imported++;
            
            if (imported % 100 == 0) {
                log.info("Imported {} DOCHEADER records...", imported);
            }
        }
        
        result.setDocHeadersImported(imported);
        result.setDocHeadersSkipped(skipped);
        
        log.info("✓ DOCHEADER import complete: {} imported, {} skipped", imported, skipped);
    }

    /**
     * Import DOCUMENTS records from source
     * 
     * @param taxYear Filter by tax year using DOCHEADER join. Pass null to import all.
     */
    private void importDocuments(JdbcTemplate sourceJdbc, int limit, boolean skipExisting, 
                                String taxYear, ImportResult result) {
        log.info("Importing DOCUMENTS records...");
        
        // Build SQL with optional tax year filter using DOCHEADER join
        StringBuilder sql = new StringBuilder("SELECT ");
        if (limit > 0) {
            sql.append("TOP ").append(limit).append(" ");
        }
        sql.append("D.DOCID, D.DOCIMAGE, D.ANNOTATION, D.FILETYPE, D.FILEEXT ")
           .append("FROM DOCUMENTS D");
        
        // Join with DOCHEADER if tax year filter is needed
        if (taxYear != null && !taxYear.trim().isEmpty()) {
            sql.append(" INNER JOIN DOCHEADER H ON D.DOCID = H.DOCID ")
               .append("WHERE H.TAXYEAR = '").append(taxYear).append("'");
            log.info("Filtering DOCUMENTS by tax year: {}", taxYear);
        }
        
        List<Map<String, Object>> rows = sourceJdbc.queryForList(sql.toString());
        
        log.info("Found {} DOCUMENTS records in source", rows.size());
        
        int imported = 0;
        int skipped = 0;
        
        for (Map<String, Object> row : rows) {
            Number docIdNum = (Number) row.get("DOCID");
            Long docId = docIdNum.longValue();
            
            if (skipExisting && documentRepository.existsById(docId)) {
                skipped++;
                continue;
            }
            
            Document document = new Document();
            document.setDocId(docId);
            document.setDocImage((byte[]) row.get("DOCIMAGE"));
            document.setAnnotation((String) row.get("ANNOTATION"));
            document.setFileType((String) row.get("FILETYPE"));
            document.setFileExt((String) row.get("FILEEXT"));
            
            documentRepository.save(document);
            imported++;
            
            if (imported % 50 == 0) {
                log.info("Imported {} DOCUMENTS records...", imported);
            }
        }
        
        result.setDocumentsImported(imported);
        result.setDocumentsSkipped(skipped);
        
        log.info("✓ DOCUMENTS import complete: {} imported, {} skipped", imported, skipped);
    }

    /**
     * Import DOCUMENTS records filtered by TAXID(s) using DOCHEADER join
     * 
     * @param taxIds List of TAXIDs to filter by
     */
    private void importDocumentsByTaxIds(JdbcTemplate sourceJdbc, List<String> taxIds, int limit, 
                                         boolean skipExisting, ImportResult result) {
        log.info("Importing DOCUMENTS records for {} TAXID(s)...", taxIds.size());
        
        // Build SQL with TAXID IN clause using DOCHEADER join
        StringBuilder sql = new StringBuilder("SELECT ");
        if (limit > 0) {
            sql.append("TOP ").append(limit).append(" ");
        }
        sql.append("D.DOCID, D.DOCIMAGE, D.ANNOTATION, D.FILETYPE, D.FILEEXT ")
           .append("FROM DOCUMENTS D ")
           .append("INNER JOIN DOCHEADER H ON D.DOCID = H.DOCID ")
           .append("WHERE H.TAXID IN (");
        
        // Build IN clause with quoted tax IDs
        for (int i = 0; i < taxIds.size(); i++) {
            if (i > 0) sql.append(", ");
            sql.append("'").append(taxIds.get(i)).append("'");
        }
        sql.append(")");
        
        log.info("Filtering DOCUMENTS by TAXIDs: {}", taxIds);
        
        List<Map<String, Object>> rows = sourceJdbc.queryForList(sql.toString());
        
        log.info("Found {} DOCUMENTS records in source", rows.size());
        
        int imported = 0;
        int skipped = 0;
        
        for (Map<String, Object> row : rows) {
            Number docIdNum = (Number) row.get("DOCID");
            Long docId = docIdNum.longValue();
            
            if (skipExisting && documentRepository.existsById(docId)) {
                skipped++;
                continue;
            }
            
            Document document = new Document();
            document.setDocId(docId);
            document.setDocImage((byte[]) row.get("DOCIMAGE"));
            document.setAnnotation((String) row.get("ANNOTATION"));
            document.setFileType((String) row.get("FILETYPE"));
            document.setFileExt((String) row.get("FILEEXT"));
            
            documentRepository.save(document);
            imported++;
            
            if (imported % 50 == 0) {
                log.info("Imported {} DOCUMENTS records...", imported);
            }
        }
        
        result.setDocumentsImported(imported);
        result.setDocumentsSkipped(skipped);
        
        log.info("✓ DOCUMENTS import complete: {} imported, {} skipped", imported, skipped);
    }

    /**
     * Create a DataSource for the source database
     * Supports both PostgreSQL and MS SQL Server
     */
    private DataSource createDataSource(String jdbcUrl, String username, String password) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        
        // Detect database type from JDBC URL and set appropriate driver
        if (jdbcUrl.contains("sqlserver")) {
            dataSource.setDriverClassName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        } else if (jdbcUrl.contains("postgresql")) {
            dataSource.setDriverClassName("org.postgresql.Driver");
        } else {
            // Default to SQL Server
            dataSource.setDriverClassName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            log.warn("Database type not detected from JDBC URL, defaulting to SQL Server driver");
        }
        
        dataSource.setUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        return dataSource;
    }

    /**
     * Import specific DOCIDs from configured source databases (application.yml)
     */
    @Transactional
    public ImportResult importSpecificDocIdsFromConfig(List<Integer> docIds, boolean skipExisting) {
        
        log.info("Using configured source databases from application.yml");
        
        return importSpecificDocIdsFromDualSources(
            sourceDatabaseConfig.getDocHeader().getJdbcUrl(),
            sourceDatabaseConfig.getDocHeader().getUsername(),
            sourceDatabaseConfig.getDocHeader().getPassword(),
            sourceDatabaseConfig.getDocuments().getJdbcUrl(),
            sourceDatabaseConfig.getDocuments().getUsername(),
            sourceDatabaseConfig.getDocuments().getPassword(),
            docIds,
            skipExisting
        );
    }

    /**
     * Import specific DOCIDs from two separate source databases
     */
    @Transactional
    public ImportResult importSpecificDocIdsFromDualSources(
            String docHeaderJdbcUrl, String docHeaderUsername, String docHeaderPassword,
            String documentsJdbcUrl, String documentsUsername, String documentsPassword,
            List<Integer> docIds, boolean skipExisting) {
        
        ImportResult result = new ImportResult();
        long startTime = System.currentTimeMillis();
        
        log.info("Starting import of specific DOCIDs from dual databases: {}", docIds);
        
        try {
            // Create connections to both source databases
            DataSource docHeaderDataSource = createDataSource(docHeaderJdbcUrl, docHeaderUsername, docHeaderPassword);
            JdbcTemplate docHeaderJdbc = new JdbcTemplate(docHeaderDataSource);
            
            DataSource documentsDataSource = createDataSource(documentsJdbcUrl, documentsUsername, documentsPassword);
            JdbcTemplate documentsJdbc = new JdbcTemplate(documentsDataSource);
            
            // Test connections
            docHeaderJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCHEADER database successfully");
            
            documentsJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to DOCUMENTS database successfully");
            
            int headersImported = 0;
            int headersSkipped = 0;
            int documentsImported = 0;
            int documentsSkipped = 0;
            
            for (Integer docId : docIds) {
                Long docIdLong = docId.longValue();
                
                // Import DOCHEADER from docHeaderJdbc
                if (!skipExisting || !docHeaderRepository.existsById(docIdLong)) {
                    String headerSql = "SELECT DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, " +
                                      "DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS " +
                                      "FROM DOCHEADER WHERE DOCID = ?";
                    
                    List<Map<String, Object>> headerRows = docHeaderJdbc.queryForList(headerSql, docId);
                    
                    if (!headerRows.isEmpty()) {
                        Map<String, Object> row = headerRows.get(0);
                        DocHeader header = new DocHeader();
                        Number docIdNum = (Number) row.get("DOCID");
                        header.setDocId(docIdNum.longValue());
                        header.setDocDb((Integer) row.get("DOCDB"));
                        header.setTaxId((String) row.get("TAXID"));
                        header.setTaxYear((String) row.get("TAXYEAR"));
                        header.setCityId((Integer) row.get("CITYID"));
                        header.setBatchId((Integer) row.get("BATCHID"));
                        header.setBatchSeq((Integer) row.get("BATCHSEQ"));
                        
                        // Convert Timestamp to LocalDateTime
                        java.sql.Timestamp timestamp = (java.sql.Timestamp) row.get("DOCDATE");
                        header.setDocDate(timestamp != null ? timestamp.toLocalDateTime() : null);
                        
                        header.setDocDesc((String) row.get("DOCDESC"));
                        header.setDocType((String) row.get("DOCTYPE"));
                        header.setFilename((String) row.get("FILENAME"));
                        header.setFileType((String) row.get("FILETYPE"));
                        header.setComment((String) row.get("COMMENT"));
                        header.setFileExt((String) row.get("FILEEXT"));
                        header.setDocStatus((String) row.get("DOCSTATUS"));
                        
                        docHeaderRepository.save(header);
                        headersImported++;
                    }
                } else {
                    headersSkipped++;
                }
                
                // Import DOCUMENT from documentsJdbc
                if (!skipExisting || !documentRepository.existsById(docIdLong)) {
                    String docSql = "SELECT DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT " +
                                   "FROM DOCUMENTS WHERE DOCID = ?";
                    
                    List<Map<String, Object>> docRows = documentsJdbc.queryForList(docSql, docId);
                    
                    if (!docRows.isEmpty()) {
                        Map<String, Object> row = docRows.get(0);
                        Document document = new Document();
                        Number docIdNum = (Number) row.get("DOCID");
                        document.setDocId(docIdNum.longValue());
                        document.setDocImage((byte[]) row.get("DOCIMAGE"));
                        document.setAnnotation((String) row.get("ANNOTATION"));
                        document.setFileType((String) row.get("FILETYPE"));
                        document.setFileExt((String) row.get("FILEEXT"));
                        
                        documentRepository.save(document);
                        documentsImported++;
                    }
                } else {
                    documentsSkipped++;
                }
            }
            
            result.setDocHeadersImported(headersImported);
            result.setDocHeadersSkipped(headersSkipped);
            result.setDocumentsImported(documentsImported);
            result.setDocumentsSkipped(documentsSkipped);
            result.setStatus("SUCCESS");
            result.setDurationMs(System.currentTimeMillis() - startTime);
            
            log.info("Import completed: {} headers, {} documents imported in {} ms",
                    headersImported, documentsImported, result.getDurationMs());
            
        } catch (Exception e) {
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - startTime);
            log.error("Import failed", e);
        }
        
        return result;
    }

    /**
     * Import specific DOCIDs from source (single database - legacy method)
     */
    @Transactional
    public ImportResult importSpecificDocIds(String jdbcUrl, String username, String password,
                                             List<Integer> docIds, boolean skipExisting) {
        
        ImportResult result = new ImportResult();
        long startTime = System.currentTimeMillis();
        
        log.info("Starting import of specific DOCIDs: {}", docIds);
        
        try {
            DataSource sourceDataSource = createDataSource(jdbcUrl, username, password);
            JdbcTemplate sourceJdbc = new JdbcTemplate(sourceDataSource);
            
            // Test connection
            sourceJdbc.queryForObject("SELECT 1", Integer.class);
            log.info("✓ Connected to source database successfully");
            
            int headersImported = 0;
            int headersSkipped = 0;
            int documentsImported = 0;
            int documentsSkipped = 0;
            
            for (Integer docId : docIds) {
                Long docIdLong = docId.longValue();
                
                // Import DOCHEADER
                if (!skipExisting || !docHeaderRepository.existsById(docIdLong)) {
                    String headerSql = "SELECT DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, " +
                                      "DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS " +
                                      "FROM DOCHEADER WHERE DOCID = ?";
                    
                    List<Map<String, Object>> headerRows = sourceJdbc.queryForList(headerSql, docId);
                    
                    if (!headerRows.isEmpty()) {
                        Map<String, Object> row = headerRows.get(0);
                        DocHeader header = new DocHeader();
                        Number docIdNum = (Number) row.get("DOCID");
                        header.setDocId(docIdNum.longValue());
                        header.setDocDb((Integer) row.get("DOCDB"));
                        header.setTaxId((String) row.get("TAXID"));
                        header.setTaxYear((String) row.get("TAXYEAR"));
                        header.setCityId((Integer) row.get("CITYID"));
                        header.setBatchId((Integer) row.get("BATCHID"));
                        header.setBatchSeq((Integer) row.get("BATCHSEQ"));
                        
                        // Convert Timestamp to LocalDateTime
                        java.sql.Timestamp timestamp = (java.sql.Timestamp) row.get("DOCDATE");
                        header.setDocDate(timestamp != null ? timestamp.toLocalDateTime() : null);
                        
                        header.setDocDesc((String) row.get("DOCDESC"));
                        header.setDocType((String) row.get("DOCTYPE"));
                        header.setFilename((String) row.get("FILENAME"));
                        header.setFileType((String) row.get("FILETYPE"));
                        header.setComment((String) row.get("COMMENT"));
                        header.setFileExt((String) row.get("FILEEXT"));
                        header.setDocStatus((String) row.get("DOCSTATUS"));
                        
                        docHeaderRepository.save(header);
                        headersImported++;
                    }
                } else {
                    headersSkipped++;
                }
                
                // Import DOCUMENT
                if (!skipExisting || !documentRepository.existsById(docIdLong)) {
                    String docSql = "SELECT DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT " +
                                   "FROM DOCUMENTS WHERE DOCID = ?";
                    
                    List<Map<String, Object>> docRows = sourceJdbc.queryForList(docSql, docId);
                    
                    if (!docRows.isEmpty()) {
                        Map<String, Object> row = docRows.get(0);
                        Document document = new Document();
                        Number docIdNum = (Number) row.get("DOCID");
                        document.setDocId(docIdNum.longValue());
                        document.setDocImage((byte[]) row.get("DOCIMAGE"));
                        document.setAnnotation((String) row.get("ANNOTATION"));
                        document.setFileType((String) row.get("FILETYPE"));
                        document.setFileExt((String) row.get("FILEEXT"));
                        
                        documentRepository.save(document);
                        documentsImported++;
                    }
                } else {
                    documentsSkipped++;
                }
            }
            
            result.setDocHeadersImported(headersImported);
            result.setDocHeadersSkipped(headersSkipped);
            result.setDocumentsImported(documentsImported);
            result.setDocumentsSkipped(documentsSkipped);
            result.setStatus("SUCCESS");
            result.setDurationMs(System.currentTimeMillis() - startTime);
            
            log.info("Import completed: {} headers, {} documents imported in {} ms",
                    headersImported, documentsImported, result.getDurationMs());
            
        } catch (Exception e) {
            result.setStatus("FAILED");
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - startTime);
            log.error("Import failed", e);
        }
        
        return result;
    }
}
