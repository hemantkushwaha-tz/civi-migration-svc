package com.civi.migration.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.ByteArrayInputStream;

/**
 * Service to upload documents to AWS S3
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class S3UploadService {

    private final S3Client s3Client;
    private final software.amazon.awssdk.services.s3.presigner.S3Presigner s3Presigner;

    @Value("${s3.bucket-name}")
    private String bucketName;

    @Value("${s3.folder-prefix:}")
    private String folderPrefix;

    /**
     * Upload PDF to S3
     *
     * @param pdfBytes PDF content as byte array
     * @param s3Key    S3 object key (path + filename) - will be prefixed with folderPrefix
     * @return S3 URL of uploaded file
     */
    public String uploadToS3(byte[] pdfBytes, String s3Key) {
        // Add folder prefix if configured
        String fullS3Key = addFolderPrefix(s3Key);
        
        log.info("Uploading to S3: bucket={}, key={}, size={} bytes", 
                bucketName, fullS3Key, pdfBytes.length);

        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(fullS3Key)
                    .contentType("application/pdf")
                    .contentLength((long) pdfBytes.length)
                    .build();

            s3Client.putObject(putObjectRequest, 
                    RequestBody.fromInputStream(
                            new ByteArrayInputStream(pdfBytes), 
                            pdfBytes.length));

            String s3Url = generateS3Url(fullS3Key);
            log.info("Successfully uploaded to S3: {}", s3Url);
            
            return s3Url;

        } catch (S3Exception e) {
            log.error("Failed to upload to S3: bucket={}, key={}", bucketName, fullS3Key, e);
            throw new RuntimeException("S3 upload failed: " + e.getMessage(), e);
        }
    }

    /**
     * Add folder prefix to S3 key if configured
     */
    private String addFolderPrefix(String s3Key) {
        if (folderPrefix == null || folderPrefix.isBlank()) {
            return s3Key;
        }
        // Ensure prefix ends with / and key doesn't start with /
        String prefix = folderPrefix.endsWith("/") ? folderPrefix : folderPrefix + "/";
        String key = s3Key.startsWith("/") ? s3Key.substring(1) : s3Key;
        return prefix + key;
    }

    /**
     * Generate S3 URL for an object
     */
    private String generateS3Url(String s3Key) {
        return String.format("s3://%s/%s", bucketName, s3Key);
    }

    /**
     * Generate presigned URL for accessing the object (valid for 1 hour)
     * 
     * @param s3Key S3 object key
     * @return Presigned URL valid for 1 hour
     */
    public String generatePresignedUrl(String s3Key) {
        return generatePresignedUrl(s3Key, 60); // Default 1 hour
    }

    /**
     * Generate presigned URL for accessing the object with custom expiration
     * 
     * @param s3Key S3 object key (will be prefixed with folderPrefix)
     * @param expirationMinutes Expiration time in minutes
     * @return Presigned URL valid for specified duration
     */
    public String generatePresignedUrl(String s3Key, int expirationMinutes) {
        // Add folder prefix if configured (same as upload)
        String fullS3Key = addFolderPrefix(s3Key);
        
        log.debug("Generating presigned URL for key: {} (expires in {} minutes)", fullS3Key, expirationMinutes);
        
        try {
            software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest presignRequest = 
                software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest.builder()
                    .signatureDuration(java.time.Duration.ofMinutes(expirationMinutes))
                    .getObjectRequest(software.amazon.awssdk.services.s3.model.GetObjectRequest.builder()
                        .bucket(bucketName)
                        .key(fullS3Key)
                        .build())
                    .build();

            software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest presignedRequest = 
                s3Presigner.presignGetObject(presignRequest);
            
            String presignedUrl = presignedRequest.url().toString();
            log.debug("Generated presigned URL: {}", presignedUrl);
            
            return presignedUrl;
            
        } catch (Exception e) {
            log.error("Failed to generate presigned URL for key: {}", fullS3Key, e);
            // Fallback to standard S3 URL
            return String.format("https://%s.s3.amazonaws.com/%s", bucketName, fullS3Key);
        }
    }

    /**
     * Check if object exists in S3
     */
    public boolean objectExists(String s3Key) {
        // Add folder prefix if configured (same as upload)
        String fullS3Key = addFolderPrefix(s3Key);
        
        try {
            HeadObjectRequest headObjectRequest = HeadObjectRequest.builder()
                    .bucket(bucketName)
                    .key(fullS3Key)
                    .build();

            s3Client.headObject(headObjectRequest);
            return true;

        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            log.error("Error checking if object exists: {}", fullS3Key, e);
            return false;
        }
    }

    /**
     * Delete object from S3
     */
    public void deleteObject(String s3Key) {
        // Add folder prefix if configured (same as upload)
        String fullS3Key = addFolderPrefix(s3Key);
        
        log.info("Deleting S3 object: bucket={}, key={}", bucketName, fullS3Key);

        try {
            DeleteObjectRequest deleteObjectRequest = DeleteObjectRequest.builder()
                    .bucket(bucketName)
                    .key(fullS3Key)
                    .build();

            s3Client.deleteObject(deleteObjectRequest);
            log.info("Successfully deleted S3 object: {}", fullS3Key);

        } catch (S3Exception e) {
            log.error("Failed to delete S3 object: {}", fullS3Key, e);
            throw new RuntimeException("S3 delete failed: " + e.getMessage(), e);
        }
    }

    /**
     * Delete all objects with a specific prefix
     * Useful for cleanup operations
     */
    public int deleteAllObjectsWithPrefix(String prefix) {
        String fullPrefix = addFolderPrefix(prefix);
        
        log.info("Deleting all S3 objects with prefix: bucket={}, prefix={}", bucketName, fullPrefix);
        
        try {
            int deletedCount = 0;
            
            // List all objects with the prefix
            ListObjectsV2Request listRequest = ListObjectsV2Request.builder()
                    .bucket(bucketName)
                    .prefix(fullPrefix)
                    .build();
            
            ListObjectsV2Response listResponse;
            
            do {
                listResponse = s3Client.listObjectsV2(listRequest);
                
                if (listResponse.contents().isEmpty()) {
                    log.info("No objects found with prefix: {}", fullPrefix);
                    break;
                }
                
                // Delete each object
                for (S3Object s3Object : listResponse.contents()) {
                    try {
                        DeleteObjectRequest deleteRequest = DeleteObjectRequest.builder()
                                .bucket(bucketName)
                                .key(s3Object.key())
                                .build();
                        
                        s3Client.deleteObject(deleteRequest);
                        deletedCount++;
                        log.debug("Deleted S3 object: {}", s3Object.key());
                    } catch (Exception e) {
                        log.error("Failed to delete S3 object: {}", s3Object.key(), e);
                    }
                }
                
                // Continue if there are more objects
                listRequest = listRequest.toBuilder()
                        .continuationToken(listResponse.nextContinuationToken())
                        .build();
                
            } while (listResponse.isTruncated());
            
            log.info("Successfully deleted {} S3 objects with prefix: {}", deletedCount, fullPrefix);
            return deletedCount;
            
        } catch (S3Exception e) {
            log.error("Failed to delete objects with prefix: {}", fullPrefix, e);
            throw new RuntimeException("S3 bulk delete failed: " + e.getMessage(), e);
        }
    }
    
    /**
     * Delete all objects in the configured folder prefix
     * Useful for demo cleanup
     */
    public int deleteAllObjectsInFolder() {
        if (folderPrefix == null || folderPrefix.isBlank()) {
            log.warn("No folder prefix configured - skipping S3 cleanup");
            return 0;
        }
        return deleteAllObjectsWithPrefix("");
    }

    /**
     * Get S3 bucket name
     */
    public String getBucketName() {
        return bucketName;
    }

    /**
     * Get S3 folder prefix
     */
    public String getFolderPrefix() {
        return folderPrefix;
    }
}
