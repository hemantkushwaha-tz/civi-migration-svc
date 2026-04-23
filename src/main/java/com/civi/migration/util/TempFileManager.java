package com.civi.migration.util;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Utility class for managing temporary files during migration
 */
@Slf4j
public class TempFileManager {

    private final String tempDir;

    public TempFileManager(String tempDir) {
        this.tempDir = tempDir;
        createTempDirectory();
    }

    /**
     * Create temporary directory if it doesn't exist
     */
    private void createTempDirectory() {
        try {
            Path path = Paths.get(tempDir);
            if (!Files.exists(path)) {
                Files.createDirectories(path);
                log.info("Created temporary directory: {}", tempDir);
            }
        } catch (IOException e) {
            log.error("Failed to create temporary directory: {}", tempDir, e);
        }
    }

    /**
     * Create a temporary file
     *
     * @param prefix Filename prefix
     * @param suffix Filename suffix
     * @return Path to temporary file
     */
    public Path createTempFile(String prefix, String suffix) throws IOException {
        Path dirPath = Paths.get(tempDir);
        return Files.createTempFile(dirPath, prefix, suffix);
    }

    /**
     * Delete a temporary file
     *
     * @param filePath Path to file to delete
     */
    public void deleteTempFile(Path filePath) {
        try {
            if (filePath != null && Files.exists(filePath)) {
                Files.delete(filePath);
                log.debug("Deleted temporary file: {}", filePath);
            }
        } catch (IOException e) {
            log.warn("Failed to delete temporary file: {}", filePath, e);
        }
    }

    /**
     * Clean up all temporary files in the temp directory
     */
    public void cleanupTempDirectory() {
        try {
            File dir = new File(tempDir);
            if (dir.exists() && dir.isDirectory()) {
                FileUtils.cleanDirectory(dir);
                log.info("Cleaned up temporary directory: {}", tempDir);
            }
        } catch (IOException e) {
            log.error("Failed to clean temporary directory: {}", tempDir, e);
        }
    }

    /**
     * Get temporary directory path
     */
    public String getTempDir() {
        return tempDir;
    }
}
