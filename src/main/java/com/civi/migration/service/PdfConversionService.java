package com.civi.migration.service;

import com.civi.migration.config.PdfConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Service to convert TIF images to PDF
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PdfConversionService {

    private final PdfConfig pdfConfig;

    /**
     * Convert TIF/TIFF image bytes to PDF bytes
     */
    public byte[] convertTifToPdf(byte[] tifBytes) throws IOException {
        log.debug("Converting TIF image to PDF (size: {} bytes)", tifBytes.length);

        // Validate minimum size for a TIF file
        if (tifBytes == null || tifBytes.length < 100) {
            throw new IOException(String.format(
                "TIF data too small or invalid (size: %d bytes). Expected complete TIF image data.", 
                tifBytes != null ? tifBytes.length : 0));
        }

        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(tifBytes);
             PDDocument document = new PDDocument()) {

            // Read the TIFF image
            BufferedImage image = ImageIO.read(inputStream);
            if (image == null) {
                throw new IOException(
                    String.format("Failed to read TIF image. Data size: %d bytes. " +
                    "The binary data may be incomplete or corrupted.", tifBytes.length));
            }

            // Create a PDF page with the same dimensions as the image
            float width = image.getWidth();
            float height = image.getHeight();
            
            PDRectangle pageSize = new PDRectangle(width, height);
            PDPage page = new PDPage(pageSize);
            document.addPage(page);

            // Convert BufferedImage to PDImageXObject
            PDImageXObject pdImage = PDImageXObject.createFromByteArray(
                    document, tifBytesToJpeg(image), "image");

            // Add image to page
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.drawImage(pdImage, 0, 0, width, height);
            }

            // Write to byte array
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            document.save(outputStream);
            
            byte[] pdfBytes = outputStream.toByteArray();
            log.debug("Successfully converted TIF to PDF (output size: {} bytes)", pdfBytes.length);
            
            return pdfBytes;

        } catch (IOException e) {
            log.error("Error converting TIF to PDF: {}", e.getMessage());
            throw new IOException("Failed to convert TIF to PDF: " + e.getMessage(), e);
        }
    }

    /**
     * Helper method to convert BufferedImage to JPEG bytes
     */
    private byte[] tifBytesToJpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(image, "JPEG", baos);
        return baos.toByteArray();
    }

    /**
     * Check if the byte array represents a TIF image
     */
    public boolean isTifImage(byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        
        // Check for TIFF signature
        // Little-endian: II* (0x49 0x49 0x2A 0x00)
        // Big-endian: MM* (0x4D 0x4D 0x00 0x2A)
        return (bytes[0] == 0x49 && bytes[1] == 0x49 && bytes[2] == 0x2A && bytes[3] == 0x00) ||
               (bytes[0] == 0x4D && bytes[1] == 0x4D && bytes[2] == 0x00 && bytes[3] == 0x2A);
    }

    /**
     * Check if the byte array represents a PDF
     */
    public boolean isPdf(byte[] bytes) {
        if (bytes == null || bytes.length < 5) {
            return false;
        }
        
        // Check for PDF signature: %PDF-
        return bytes[0] == 0x25 && bytes[1] == 0x50 && bytes[2] == 0x44 && 
               bytes[3] == 0x46 && bytes[4] == 0x2D;
    }
}
