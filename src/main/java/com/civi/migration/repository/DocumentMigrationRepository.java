package com.civi.migration.repository;

import com.civi.migration.model.DocumentMigration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DocumentMigrationRepository extends JpaRepository<DocumentMigration, Long> {

    /**
     * Check if a document group has already been migrated successfully
     */
    @Query("SELECT m FROM DocumentMigration m " +
            "WHERE m.taxId = :taxId " +
            "AND m.taxYear = :taxYear " +
            "AND m.docDesc = :docDesc " +
            "AND m.docType = :docType " +
            "AND m.batchId = :batchId " +
            "AND m.migrationStatus = 'COMPLETED'")
    Optional<DocumentMigration> findSuccessfulMigration(String taxId, String taxYear, 
                                                         String docDesc, String docType, 
                                                         Integer batchId);

    /**
     * Check if migration already exists
     */
    boolean existsByTaxIdAndTaxYearAndDocDescAndDocTypeAndBatchIdAndMigrationStatus(
            String taxId, String taxYear, String docDesc, String docType, 
            Integer batchId, String migrationStatus);

    /**
     * Alias for checking if migration exists with SUCCESS status
     */
    default boolean existsByGroupKeyAndStatus(String taxId, String taxYear, String docDesc,
                                               String docType, Integer batchId, String status) {
        return existsByTaxIdAndTaxYearAndDocDescAndDocTypeAndBatchIdAndMigrationStatus(
                taxId, taxYear, docDesc, docType, batchId, status);
    }

    /**
     * Find document migration by ID
     */
    Optional<DocumentMigration> findByMigrationId(Long migrationId);
}
