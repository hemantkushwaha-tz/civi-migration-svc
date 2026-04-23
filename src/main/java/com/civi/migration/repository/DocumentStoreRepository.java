package com.civi.migration.repository;

import com.civi.migration.model.DocumentStore;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DocumentStoreRepository extends JpaRepository<DocumentStore, UUID> {

    List<DocumentStore> findBySourceType(String sourceType);

    List<DocumentStore> findByProcessStatus(String processStatus);

    List<DocumentStore> findByTenantUserId(String tenantUserId);

    @Query("SELECT d FROM DocumentStore d WHERE d.sourceReferenceId = :sourceReferenceId AND d.isDeleted = false")
    List<DocumentStore> findBySourceReferenceIdAndNotDeleted(@Param("sourceReferenceId") UUID sourceReferenceId);

    @Query("SELECT d FROM DocumentStore d WHERE d.finYear = :finYear AND d.isDeleted = false")
    List<DocumentStore> findByFinYearAndNotDeleted(@Param("finYear") Long finYear);
}
