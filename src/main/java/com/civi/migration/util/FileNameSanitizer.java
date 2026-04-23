package com.civi.migration.util;

import org.apache.commons.lang3.StringUtils;

/**
 * Utility class for sanitizing filenames to be safe for file systems and S3
 */
public class FileNameSanitizer {

    private static final String INVALID_CHARS = "[/\\\\:*?\"<>|]";
    private static final String REPLACEMENT = "";
    private static final int MAX_FILENAME_LENGTH = 200;

    /**
     * Sanitize a filename by removing invalid characters and limiting length
     *
     * @param filename The original filename
     * @return Sanitized filename safe for file systems
     */
    public static String sanitize(String filename) {
        if (StringUtils.isBlank(filename)) {
            return "unnamed";
        }

        // Remove invalid characters
        String sanitized = filename.replaceAll(INVALID_CHARS, REPLACEMENT);

        // Replace multiple spaces with single space
        sanitized = sanitized.replaceAll("\\s+", "_");

        // Remove leading/trailing underscores
        sanitized = sanitized.replaceAll("^_+|_+$", "");

        // Replace multiple underscores with single underscore
        sanitized = sanitized.replaceAll("_+", "_");

        // Limit length
        if (sanitized.length() > MAX_FILENAME_LENGTH) {
            sanitized = sanitized.substring(0, MAX_FILENAME_LENGTH);
        }

        // Ensure not empty
        if (StringUtils.isBlank(sanitized)) {
            return "unnamed";
        }

        return sanitized;
    }

    /**
     * Create a safe S3 key from components
     *
     * @param components Path components to join
     * @return Safe S3 key path
     */
    public static String createS3Key(String... components) {
        StringBuilder key = new StringBuilder();

        for (int i = 0; i < components.length; i++) {
            if (i > 0) {
                key.append("/");
            }
            key.append(sanitize(components[i]));
        }

        return key.toString();
    }
}
