package com.civi.migration.controller;

import com.civi.migration.model.DocumentMigration;
import com.civi.migration.repository.DocumentMigrationRepository;
import com.civi.migration.service.MigrationOrchestratorService;
import com.civi.migration.service.S3UploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * REST API controller for document migration operations
 */
@RestController
@RequestMapping("/api/migration")
@RequiredArgsConstructor
@Slf4j
public class MigrationController {

    private final MigrationOrchestratorService migrationService;
    private final DocumentMigrationRepository documentMigrationRepository;
    private final S3UploadService s3UploadService;

    /**
     * Start the migration process
     * 
     * @param skipExisting Whether to skip already migrated documents
     * @return Migration result
     */
    @PostMapping("/start")
    public ResponseEntity<Map<String, Object>> startMigration(
            @RequestParam(defaultValue = "true") boolean skipExisting) {
        
        log.info("Migration start requested. Skip existing: {}", skipExisting);
        
        try {
            long startTime = System.currentTimeMillis();
            
            MigrationOrchestratorService.MigrationResult result = 
                    migrationService.executeMigration(skipExisting);
            
            long duration = System.currentTimeMillis() - startTime;
            
            Map<String, Object> response = new HashMap<>();
            response.put("status", "completed");
            response.put("totalGroups", result.getTotalGroups());
            response.put("successCount", result.getSuccessCount());
            response.put("failureCount", result.getFailureCount());
            response.put("successRate", String.format("%.2f%%", result.getSuccessRate()));
            response.put("durationMs", duration);
            response.put("durationSeconds", duration / 1000.0);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Migration failed", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("status", "failed");
            errorResponse.put("error", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }

    /**
     * Health check endpoint
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "UP");
        response.put("service", "Document Migration Service");
        return ResponseEntity.ok(response);
    }

    /**
     * Get migration status/statistics
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        // This could be enhanced to show real-time progress
        Map<String, Object> response = new HashMap<>();
        response.put("status", "ready");
        response.put("message", "Migration service is ready to process documents");
        return ResponseEntity.ok(response);
    }

    /**
     * Get presigned URL for a migrated document by migration ID
     * 
     * @param migrationId Document migration ID
     * @param expirationMinutes Expiration time in minutes (default: 60)
     * @return Presigned URL and document metadata
     */
    @GetMapping("/document/{migrationId}/presigned-url")
    public ResponseEntity<Map<String, Object>> getPresignedUrl(
            @PathVariable Long migrationId,
            @RequestParam(defaultValue = "60") int expirationMinutes) {
        
        log.info("Presigned URL requested for migrationId: {}, expiration: {} minutes", 
                migrationId, expirationMinutes);
        
        try {
            // Find the document migration record
            Optional<DocumentMigration> migrationOpt = documentMigrationRepository.findByMigrationId(migrationId);
            
            if (migrationOpt.isEmpty()) {
                Map<String, Object> errorResponse = new HashMap<>();
                errorResponse.put("error", "Document not found");
                errorResponse.put("migrationId", migrationId);
                return ResponseEntity.notFound().build();
            }
            
            DocumentMigration migration = migrationOpt.get();
            
            // Check if migration was successful
            if (!"COMPLETED".equals(migration.getMigrationStatus())) {
                Map<String, Object> errorResponse = new HashMap<>();
                errorResponse.put("error", "Document migration was not successful");
                errorResponse.put("migrationId", migrationId);
                errorResponse.put("status", migration.getMigrationStatus());
                errorResponse.put("errorMessage", migration.getErrorMessage());
                return ResponseEntity.badRequest().body(errorResponse);
            }
            
            // Generate presigned URL
            String s3Key = migration.getS3Key();
            String presignedUrl = s3UploadService.generatePresignedUrl(s3Key, expirationMinutes);
            
            // Build response
            Map<String, Object> response = new HashMap<>();
            response.put("migrationId", migration.getMigrationId());
            response.put("taxId", migration.getTaxId());
            response.put("taxYear", migration.getTaxYear());
            response.put("docDesc", migration.getDocDesc());
            response.put("docType", migration.getDocType());
            response.put("batchId", migration.getBatchId());
            response.put("pageCount", migration.getPageCount());
            response.put("fileSizeBytes", migration.getFileSizeBytes());
            response.put("s3Bucket", migration.getS3Bucket());
            response.put("s3Key", s3Key);
            response.put("presignedUrl", presignedUrl);
            response.put("expiresInMinutes", expirationMinutes);
            response.put("createdDate", migration.getCreatedDate());
            
            log.info("Presigned URL generated successfully for migrationId: {}", migrationId);
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Failed to generate presigned URL for migrationId: {}", migrationId, e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("error", "Failed to generate presigned URL");
            errorResponse.put("message", e.getMessage());
            errorResponse.put("migrationId", migrationId);
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }

    /**
     * Get all migrated documents
     * 
     * @return List of all document migrations
     */
    @GetMapping("/documents")
    public ResponseEntity<Map<String, Object>> getAllDocuments() {
        log.info("Fetching all migrated documents");
        
        try {
            var documents = documentMigrationRepository.findAll();
            
            Map<String, Object> response = new HashMap<>();
            response.put("total", documents.size());
            response.put("documents", documents);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Failed to fetch documents", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("error", "Failed to fetch documents");
            errorResponse.put("message", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }
    
    /**
     * Cleanup endpoint - Delete all migration records and S3 objects
     * Useful for demo/testing - resets migration to clean state
     * 
     * @param confirmDelete Safety parameter - must be "yes" to proceed
     * @return Cleanup result
     */
    @DeleteMapping("/cleanup")
    public ResponseEntity<Map<String, Object>> cleanup(
            @RequestParam(defaultValue = "no") String confirmDelete) {
        
        log.info("Cleanup requested. Confirm: {}", confirmDelete);
        
        if (!"yes".equalsIgnoreCase(confirmDelete)) {
            Map<String, Object> response = new HashMap<>();
            response.put("error", "Cleanup requires confirmation");
            response.put("message", "Add query parameter: ?confirmDelete=yes");
            response.put("warning", "This will DELETE all migration records and S3 objects!");
            return ResponseEntity.badRequest().body(response);
        }
        
        try {
            long startTime = System.currentTimeMillis();
            
            // Count records before deletion
            long dbRecordsBefore = documentMigrationRepository.count();
            
            log.warn("⚠️  CLEANUP STARTING - Deleting {} migration records and all S3 objects", dbRecordsBefore);
            
            // Delete all S3 objects in the folder
            int s3ObjectsDeleted = s3UploadService.deleteAllObjectsInFolder();
            
            // Delete all migration records from database
            documentMigrationRepository.deleteAll();
            
            long duration = System.currentTimeMillis() - startTime;
            
            Map<String, Object> response = new HashMap<>();
            response.put("status", "success");
            response.put("message", "Cleanup completed successfully");
            response.put("databaseRecordsDeleted", dbRecordsBefore);
            response.put("s3ObjectsDeleted", s3ObjectsDeleted);
            response.put("durationMs", duration);
            response.put("s3Bucket", s3UploadService.getBucketName());
            response.put("s3FolderPrefix", s3UploadService.getFolderPrefix());
            
            log.info("✅ Cleanup completed: {} DB records deleted, {} S3 objects deleted in {} ms", 
                    dbRecordsBefore, s3ObjectsDeleted, duration);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Cleanup failed", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("status", "failed");
            errorResponse.put("error", "Cleanup failed");
            errorResponse.put("message", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }
}
