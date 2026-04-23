package com.civi.migration.controller;

import com.civi.migration.service.DirectMigrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * REST API controller for direct migration (source DB -> S3 -> local tracking)
 * Skips intermediate local storage of source data
 */
@RestController
@RequestMapping("/api/direct-migration")
@RequiredArgsConstructor
@Slf4j
public class DirectMigrationController {

    private final DirectMigrationService directMigrationService;

    /**
     * Execute direct migration from source databases to S3
     * 
     * Request body example:
     * {
     *   "taxYear": "2017",
     *   "limit": 100,
     *   "skipExisting": true
     * }
     */
    @PostMapping("/start")
    public ResponseEntity<Map<String, Object>> startDirectMigration(
            @RequestBody DirectMigrationRequest request) {
        
        log.info("Direct migration requested");
        log.info("Tax Year: {}, Limit: {}, Skip Existing: {}",
                request.getTaxYear() != null ? request.getTaxYear() : "all",
                request.getLimit() != null ? request.getLimit() : "unlimited",
                request.getSkipExisting() != null ? request.getSkipExisting() : true);
        
        try {
            DirectMigrationService.DirectMigrationResult result = 
                    directMigrationService.executeDirectMigration(
                            request.getTaxYear(),
                            request.getLimit() != null ? request.getLimit() : 0,
                            request.getSkipExisting() != null ? request.getSkipExisting() : true
                    );
            
            Map<String, Object> response = new HashMap<>();
            response.put("status", result.getStatus());
            response.put("totalGroups", result.getTotalGroups());
            response.put("successCount", result.getSuccessCount());
            response.put("failureCount", result.getFailureCount());
            response.put("durationMs", result.getDurationMs());
            response.put("durationSeconds", result.getDurationMs() / 1000.0);
            
            if (result.getErrorMessage() != null) {
                response.put("errorMessage", result.getErrorMessage());
            }
            
            if ("SUCCESS".equals(result.getStatus())) {
                return ResponseEntity.ok(response);
            } else {
                return ResponseEntity.internalServerError().body(response);
            }
            
        } catch (Exception e) {
            log.error("Direct migration failed", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("status", "FAILED");
            errorResponse.put("error", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }

    /**
     * Execute direct migration for specific TAXIDs
     * 
     * Request body example:
     * {
     *   "taxIds": ["123-45-6789", "987-65-4321"],
     *   "limit": 100,
     *   "skipExisting": true
     * }
     */
    @PostMapping("/by-taxids")
    public ResponseEntity<Map<String, Object>> startDirectMigrationByTaxIds(
            @RequestBody DirectMigrationByTaxIdsRequest request) {
        
        log.info("Direct migration by TAXIDs requested");
        log.info("TAXID Count: {}, Limit: {}, Skip Existing: {}",
                request.getTaxIds() != null ? request.getTaxIds().size() : 0,
                request.getLimit() != null ? request.getLimit() : "unlimited",
                request.getSkipExisting() != null ? request.getSkipExisting() : true);
        
        if (request.getTaxIds() == null || request.getTaxIds().isEmpty()) {
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("status", "FAILED");
            errorResponse.put("error", "TAXID list cannot be empty");
            return ResponseEntity.badRequest().body(errorResponse);
        }
        
        try {
            DirectMigrationService.DirectMigrationResult result = 
                    directMigrationService.executeDirectMigrationByTaxIds(
                            request.getTaxIds(),
                            request.getLimit() != null ? request.getLimit() : 0,
                            request.getSkipExisting() != null ? request.getSkipExisting() : true
                    );
            
            Map<String, Object> response = new HashMap<>();
            response.put("status", result.getStatus());
            response.put("taxIds", request.getTaxIds());
            response.put("taxIdCount", request.getTaxIds().size());
            response.put("totalGroups", result.getTotalGroups());
            response.put("successCount", result.getSuccessCount());
            response.put("failureCount", result.getFailureCount());
            response.put("durationMs", result.getDurationMs());
            response.put("durationSeconds", result.getDurationMs() / 1000.0);
            
            if (result.getErrorMessage() != null) {
                response.put("errorMessage", result.getErrorMessage());
            }
            
            if ("SUCCESS".equals(result.getStatus())) {
                return ResponseEntity.ok(response);
            } else {
                return ResponseEntity.internalServerError().body(response);
            }
            
        } catch (Exception e) {
            log.error("Direct migration by TAXIDs failed", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("status", "FAILED");
            errorResponse.put("error", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }

    /**
     * Get migration status/statistics
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getMigrationStatus(
            @RequestParam(required = false) String taxYear) {
        
        // TODO: Implement status query from document_migration table
        Map<String, Object> response = new HashMap<>();
        response.put("message", "Status endpoint - to be implemented");
        response.put("taxYear", taxYear);
        
        return ResponseEntity.ok(response);
    }

    /**
     * Request object for direct migration
     */
    public static class DirectMigrationRequest {
        private String taxYear;
        private Integer limit;
        private Boolean skipExisting;

        public String getTaxYear() { return taxYear; }
        public void setTaxYear(String taxYear) { this.taxYear = taxYear; }
        
        public Integer getLimit() { return limit; }
        public void setLimit(Integer limit) { this.limit = limit; }
        
        public Boolean getSkipExisting() { return skipExisting; }
        public void setSkipExisting(Boolean skipExisting) { this.skipExisting = skipExisting; }
    }

    /**
     * Request object for direct migration by TAXIDs
     */
    public static class DirectMigrationByTaxIdsRequest {
        private java.util.List<String> taxIds;
        private Integer limit;
        private Boolean skipExisting;

        public java.util.List<String> getTaxIds() { return taxIds; }
        public void setTaxIds(java.util.List<String> taxIds) { this.taxIds = taxIds; }
        
        public Integer getLimit() { return limit; }
        public void setLimit(Integer limit) { this.limit = limit; }
        
        public Boolean getSkipExisting() { return skipExisting; }
        public void setSkipExisting(Boolean skipExisting) { this.skipExisting = skipExisting; }
    }
}
