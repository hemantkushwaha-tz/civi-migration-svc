package com.civi.migration.service;

import com.civi.migration.model.DocHeader;
import com.civi.migration.model.Document;
import com.civi.migration.model.DocumentGroup;
import com.civi.migration.model.DocumentGroupMetadata;
import com.civi.migration.repository.DocHeaderRepository;
import com.civi.migration.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Service to fetch and group documents from database
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentGroupingService {

    private final DocHeaderRepository docHeaderRepository;
    private final DocumentRepository documentRepository;

    /**
     * Get all distinct document groups (metadata only - no binary data)
     * This is used for batch processing to avoid loading all data at once
     */
    @Transactional(readOnly = true)
    public List<DocumentGroupMetadata> getAllDocumentGroupsMetadata() {
        log.info("Fetching all document group metadata from database");
        
        List<Object> rawGroups = docHeaderRepository.findDistinctDocumentGroups();
        List<DocumentGroupMetadata> groups = new ArrayList<>();

        for (Object obj : rawGroups) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) obj;
            
            String taxId = (String) map.get("taxId");
            String taxYear = (String) map.get("taxYear");
            String docDesc = (String) map.get("docDesc");
            String docType = (String) map.get("docType");
            Integer batchId = (Integer) map.get("batchId");

            // Count documents in this group
            long count = docHeaderRepository.countByGroupKey(
                    taxId, taxYear, docDesc, docType, batchId);

            DocumentGroupMetadata metadata = DocumentGroupMetadata.builder()
                    .taxId(taxId)
                    .taxYear(taxYear)
                    .docDesc(docDesc)
                    .docType(docType)
                    .batchId(batchId)
                    .documentCount((int) count)
                    .build();
            
            groups.add(metadata);
        }

        log.info("Found {} document groups", groups.size());
        return groups;
    }

    /**
     * Get all distinct document groups with full data (for small datasets)
     * WARNING: This loads all binary data into memory
     */
    @Transactional(readOnly = true)
    public List<DocumentGroup> getAllDocumentGroups() {
        log.info("Fetching all document groups from database");
        
        List<Object> rawGroups = docHeaderRepository.findDistinctDocumentGroups();
        List<DocumentGroup> groups = new ArrayList<>();

        for (Object obj : rawGroups) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) obj;
            
            String taxId = (String) map.get("taxId");
            String taxYear = (String) map.get("taxYear");
            String docDesc = (String) map.get("docDesc");
            String docType = (String) map.get("docType");
            Integer batchId = (Integer) map.get("batchId");

            DocumentGroup group = loadDocumentGroup(taxId, taxYear, docDesc, docType, batchId);
            if (group != null && !group.getPages().isEmpty()) {
                groups.add(group);
            }
        }

        log.info("Found {} document groups", groups.size());
        return groups;
    }

    /**
     * Load a complete document group with all binary data
     * This ensures all pages of a group are loaded together
     */
    @Transactional(readOnly = true)
    public DocumentGroup loadDocumentGroup(String taxId, String taxYear, String docDesc,
                                           String docType, Integer batchId) {
        // Fetch all headers for this group
        List<DocHeader> headers = docHeaderRepository.findByGroupKey(
                taxId, taxYear, docDesc, docType, batchId);

        if (headers.isEmpty()) {
            return null;
        }

        // Fetch all document binaries for this group
        List<Long> docIds = headers.stream()
                .map(DocHeader::getDocId)
                .collect(Collectors.toList());

        List<Document> documents = documentRepository.findByDocIdIn(docIds);
        
        // Create map for quick lookup
        Map<Long, Document> docMap = documents.stream()
                .collect(Collectors.toMap(Document::getDocId, doc -> doc));

        // Build document pages
        List<DocumentGroup.DocumentPage> pages = new ArrayList<>();
        for (DocHeader header : headers) {
            Document doc = docMap.get(header.getDocId());
            if (doc != null && doc.getDocImage() != null) {
                pages.add(DocumentGroup.DocumentPage.builder()
                        .docId(header.getDocId())
                        .batchSeq(header.getBatchSeq())
                        .content(doc.getDocImage())
                        .fileType(doc.getFileType())
                        .fileExt(doc.getFileExt())
                        .build());
            } else {
                log.warn("Missing document binary for DOCID: {}", header.getDocId());
            }
        }

        if (pages.isEmpty()) {
            return null;
        }

        DocumentGroup group = DocumentGroup.builder()
                .taxId(taxId)
                .taxYear(taxYear)
                .docDesc(docDesc)
                .docType(docType)
                .batchId(batchId)
                .docIds(docIds)
                .pages(pages)
                .build();
        
        group.generateGroupKey();
        return group;
    }

    /**
     * Get a specific document group
     */
    @Transactional(readOnly = true)
    public DocumentGroup getDocumentGroup(String taxId, String taxYear, String docDesc,
                                          String docType, Integer batchId) {
        log.info("Fetching document group: {}/{}/{}/{}/{}", taxId, taxYear, docDesc, docType, batchId);

        List<DocHeader> headers = docHeaderRepository.findByGroupKey(
                taxId, taxYear, docDesc, docType, batchId);

        if (headers.isEmpty()) {
            return null;
        }

        List<Long> docIds = headers.stream()
                .map(DocHeader::getDocId)
                .collect(Collectors.toList());

        List<Document> documents = documentRepository.findByDocIdIn(docIds);
        Map<Long, Document> docMap = documents.stream()
                .collect(Collectors.toMap(Document::getDocId, doc -> doc));

        List<DocumentGroup.DocumentPage> pages = new ArrayList<>();
        for (DocHeader header : headers) {
            Document doc = docMap.get(header.getDocId());
            if (doc != null && doc.getDocImage() != null) {
                pages.add(DocumentGroup.DocumentPage.builder()
                        .docId(header.getDocId())
                        .batchSeq(header.getBatchSeq())
                        .content(doc.getDocImage())
                        .fileType(doc.getFileType())
                        .fileExt(doc.getFileExt())
                        .build());
            }
        }

        DocumentGroup group = DocumentGroup.builder()
                .taxId(taxId)
                .taxYear(taxYear)
                .docDesc(docDesc)
                .docType(docType)
                .batchId(batchId)
                .docIds(docIds)
                .pages(pages)
                .build();

        group.generateGroupKey();
        return group;
    }
}
