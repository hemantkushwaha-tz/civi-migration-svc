package com.civi.migration.service;

import com.civi.migration.model.DocumentGroup;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Service to merge multiple PDFs into a single PDF
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PdfMergeService {

    private final PdfConversionService pdfConversionService;

    /**
     * Check if the byte array represents a TIF image
     */
    public boolean isTifImage(byte[] bytes) {
        return pdfConversionService.isTifImage(bytes);
    }

    /**
     * Check if the byte array represents a PDF
     */
    public boolean isPdf(byte[] bytes) {
        return pdfConversionService.isPdf(bytes);
    }

    /**
     * Convert TIF to PDF
     */
    public byte[] convertTifToPdf(byte[] tifBytes) throws IOException {
        return pdfConversionService.convertTifToPdf(tifBytes);
    }

    /**
     * Process a document group and create a single merged PDF
     * Handles TIF to PDF conversion and PDF merging
     */
    public byte[] processAndMergeDocumentGroup(DocumentGroup group) throws IOException {
        log.info("Processing document group: {} ({} pages)", 
                group.getGroupKey(), group.getPages().size());

        if (group.getPages().isEmpty()) {
            throw new IllegalArgumentException("Document group has no pages");
        }

        // Convert all pages to PDF if needed
        List<byte[]> pdfBytes = new ArrayList<>();
        
        for (DocumentGroup.DocumentPage page : group.getPages()) {
            byte[] content = page.getContent();
            
            if (pdfConversionService.isTifImage(content)) {
                log.debug("Converting TIF page (DOCID: {}) to PDF", page.getDocId());
                byte[] convertedPdf = pdfConversionService.convertTifToPdf(content);
                pdfBytes.add(convertedPdf);
            } else if (pdfConversionService.isPdf(content)) {
                log.debug("Adding PDF page (DOCID: {})", page.getDocId());
                pdfBytes.add(content);
            } else {
                log.warn("Unknown file format for DOCID: {}, skipping", page.getDocId());
            }
        }

        if (pdfBytes.isEmpty()) {
            throw new IOException("No valid PDF pages to merge");
        }

        // If only one PDF, return it directly
        if (pdfBytes.size() == 1) {
            log.info("Single page document, no merging needed");
            return pdfBytes.get(0);
        }

        // Merge all PDFs
        log.info("Merging {} PDF pages into single document", pdfBytes.size());
        return mergePdfs(pdfBytes);
    }

    /**
     * Merge multiple PDF byte arrays into a single PDF
     * PDFBox 3.x compatible implementation
     */
    private byte[] mergePdfs(List<byte[]> pdfBytesList) throws IOException {
        PDFMergerUtility merger = new PDFMergerUtility();
        ByteArrayOutputStream mergedOutput = new ByteArrayOutputStream();

        try {
            // Add all PDFs to the merger using RandomAccessReadBuffer (PDFBox 3.x)
            for (byte[] pdfBytes : pdfBytesList) {
                RandomAccessReadBuffer buffer = new RandomAccessReadBuffer(pdfBytes);
                merger.addSource(buffer);
            }

            // Set destination
            merger.setDestinationStream(mergedOutput);

            // Merge documents (PDFBox 3.x - no MemoryUsageSetting parameter)
            merger.mergeDocuments(null);

            byte[] result = mergedOutput.toByteArray();
            log.info("Successfully merged PDFs. Final size: {} bytes", result.length);
            
            return result;

        } catch (IOException e) {
            log.error("Error merging PDFs", e);
            throw e;
        } finally {
            mergedOutput.close();
        }
    }

    /**
     * Validate PDF integrity
     */
    public boolean validatePdf(byte[] pdfBytes) {
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdfBytes))) {
            int pageCount = document.getNumberOfPages();
            log.debug("PDF validation successful. Page count: {}", pageCount);
            return pageCount > 0;
        } catch (IOException e) {
            log.error("PDF validation failed", e);
            return false;
        }
    }

    /**
     * Get page count from PDF
     */
    public int getPageCount(byte[] pdfBytes) throws IOException {
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdfBytes))) {
            return document.getNumberOfPages();
        }
    }
}
