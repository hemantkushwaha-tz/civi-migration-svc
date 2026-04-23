package com.civi.migration.repository;

import com.civi.migration.model.Document;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DocumentRepository extends JpaRepository<Document, Long> {

    /**
     * Find documents by list of DOCIDs
     * Explicitly select columns to ensure correct order
     */
    @Query("SELECT d FROM Document d WHERE d.docId IN :docIds ORDER BY d.docId")
    List<Document> findByDocIdIn(List<Long> docIds);
}
