package com.civi.migration.repository;

import com.civi.migration.model.DocHeader;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DocHeaderRepository extends JpaRepository<DocHeader, Long> {

    /**
     * Find all distinct document groups based on composite key
     */
    @Query("SELECT DISTINCT new map(" +
            "h.taxId as taxId, " +
            "h.taxYear as taxYear, " +
            "h.docDesc as docDesc, " +
            "h.docType as docType, " +
            "h.batchId as batchId) " +
            "FROM DocHeader h " +
            "ORDER BY h.taxId, h.taxYear, h.batchId, h.docDesc")
    List<Object> findDistinctDocumentGroups();

    /**
     * Find all headers for a specific document group
     */
    @Query("SELECT h FROM DocHeader h " +
            "WHERE h.taxId = :taxId " +
            "AND h.taxYear = :taxYear " +
            "AND h.docDesc = :docDesc " +
            "AND h.docType = :docType " +
            "AND h.batchId = :batchId " +
            "ORDER BY h.docId, h.batchSeq")
    List<DocHeader> findByGroupKey(String taxId, String taxYear, String docDesc, 
                                     String docType, Integer batchId);

    /**
     * Check if a group has already been migrated
     */
    @Query("SELECT COUNT(h) FROM DocHeader h " +
            "WHERE h.taxId = :taxId " +
            "AND h.taxYear = :taxYear " +
            "AND h.docDesc = :docDesc " +
            "AND h.docType = :docType " +
            "AND h.batchId = :batchId")
    long countByGroupKey(String taxId, String taxYear, String docDesc, 
                         String docType, Integer batchId);
}
