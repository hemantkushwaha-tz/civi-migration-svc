package com.civi.migration.controller;

import com.civi.migration.service.SourceDataImportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * REST API controller for importing source data from Microsoft SQL Server
 * Uses dual database configuration (separate DOCHEADER and DOCUMENTS databases)
 */
@RestController
@RequestMapping("/api/import")
@RequiredArgsConstructor
@Slf4j
public class SourceDataImportController {

    private final SourceDataImportService importService;

    /**
     * Import data from configured source databases (application.yml)
     * This is the simplest endpoint - uses the database configuration from application.yml
     *
     * Request body example:
     * {
     *   "limit": 1000,
     *   "skipExisting": true,
     *   "taxYear": "2017"
     * }
     */
    // importing to local db first than do migration
    @PostMapping("/from-configured-sources")
    public ResponseEntity<Map<String, Object>> importFromConfiguredSources(
            @RequestBody ConfiguredImportRequest request) {
        
        log.info("Import requested from configured sources (application.yml)");
        if (request.getTaxYear() != null) {
            log.info("Filtering by tax year: {}", request.getTaxYear());
        }
        
        try {
            SourceDataImportService.ImportResult result = importService.importFromConfiguredSources(
                    request.getLimit() != null ? request.getLimit() : 0,
                    request.getSkipExisting() != null ? request.getSkipExisting() : true,
                    request.getTaxYear()
            );
            
            return buildResponse(result);
            
        } catch (Exception e) {
            log.error("Import failed", e);
            return buildErrorResponse(e);
        }
    }

    /**
     * Import data by TAXID(s) from configured databases (application.yml)
     *
     * Request body example:
     * {
     *   "taxIds": ["123-45-6789", "987-65-4321"],
     *   "limit": 1000,
     *   "skipExisting": true
     * }
     */
    @PostMapping("/by-taxid")
    public ResponseEntity<Map<String, Object>> importByTaxIds(
            @RequestBody TaxIdImportRequest request) {
        
        log.info("Import requested for {} TAXID(s)", request.getTaxIds().size());
        
        try {
            SourceDataImportService.ImportResult result = importService.importByTaxIds(
                    request.getTaxIds(),
                    request.getLimit() != null ? request.getLimit() : 0,
                    request.getSkipExisting() != null ? request.getSkipExisting() : true
            );
            
            Map<String, Object> response = buildResponseMap(result);
            response.put("taxIds", request.getTaxIds());
            response.put("taxIdCount", request.getTaxIds().size());
            
            return "SUCCESS".equals(result.getStatus()) 
                    ? ResponseEntity.ok(response) 
                    : ResponseEntity.internalServerError().body(response);
            
        } catch (Exception e) {
            log.error("Import failed", e);
            return buildErrorResponse(e);
        }
    }

    // Helper methods
    private ResponseEntity<Map<String, Object>> buildResponse(SourceDataImportService.ImportResult result) {
        Map<String, Object> response = buildResponseMap(result);
        
        if ("SUCCESS".equals(result.getStatus())) {
            return ResponseEntity.ok(response);
        } else {
            return ResponseEntity.internalServerError().body(response);
        }
    }

    private Map<String, Object> buildResponseMap(SourceDataImportService.ImportResult result) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", result.getStatus());
        response.put("docHeadersImported", result.getDocHeadersImported());
        response.put("documentsImported", result.getDocumentsImported());
        response.put("docHeadersSkipped", result.getDocHeadersSkipped());
        response.put("documentsSkipped", result.getDocumentsSkipped());
        response.put("durationMs", result.getDurationMs());
        response.put("durationSeconds", result.getDurationMs() / 1000.0);
        
        if (result.getErrorMessage() != null) {
            response.put("errorMessage", result.getErrorMessage());
        }
        
        return response;
    }

    private ResponseEntity<Map<String, Object>> buildErrorResponse(Exception e) {
        Map<String, Object> errorResponse = new HashMap<>();
        errorResponse.put("status", "FAILED");
        errorResponse.put("error", e.getMessage());
        return ResponseEntity.internalServerError().body(errorResponse);
    }

    // ===== Request DTOs =====

    /**
     * Request for import from configured sources (application.yml)
     */
    public static class ConfiguredImportRequest {
        private Integer limit;
        private Boolean skipExisting;
        private String taxYear;

        public Integer getLimit() { return limit; }
        public void setLimit(Integer limit) { this.limit = limit; }
        
        public Boolean getSkipExisting() { return skipExisting; }
        public void setSkipExisting(Boolean skipExisting) { this.skipExisting = skipExisting; }
        
        public String getTaxYear() { return taxYear; }
        public void setTaxYear(String taxYear) { this.taxYear = taxYear; }
    }

    /**
     * Request for importing by TAXID(s)
     */
    public static class TaxIdImportRequest {
        private List<String> taxIds;
        private Integer limit;
        private Boolean skipExisting;

        public List<String> getTaxIds() { return taxIds; }
        public void setTaxIds(List<String> taxIds) { this.taxIds = taxIds; }
        
        public Integer getLimit() { return limit; }
        public void setLimit(Integer limit) { this.limit = limit; }
        
        public Boolean getSkipExisting() { return skipExisting; }
        public void setSkipExisting(Boolean skipExisting) { this.skipExisting = skipExisting; }
    }

}
