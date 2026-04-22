# Document Migration Service

Spring Boot application to migrate documents from database (DOCHEADER + DOCUMENTS tables) to AWS S3 with intelligent grouping and PDF consolidation.

## Features

- ✅ Groups documents by composite key: `TAXID + TAXYEAR + DOCDESC + DOCTYPE + BATCHID`
- ✅ **Smart Processing:**
  - Single TIF → Upload as TIF (no conversion)
  - Multiple TIFs → Convert to PDF and merge
  - Single PDF → Upload as PDF
  - Multiple PDFs → Upload separately (no merging)
  - Mixed files → Convert TIFs, upload all separately
- ✅ Uploads to AWS S3 with organized folder structure
- ✅ Stores migration metadata in tracking table
- ✅ Skip already migrated documents (resume capability)
- ✅ Batch processing by complete groups (never splits multi-page documents)
- ✅ Dry-run mode for testing
- ✅ REST API for triggering migrations
- ✅ Comprehensive error handling and logging

## Prerequisites

- Java 17 or higher
- Maven 3.6+
- SQL Server / Oracle / PostgreSQL database
- AWS S3 bucket and credentials
- Minimum 2GB RAM recommended

## Project Structure

```
document-migration/
├── src/main/java/com/civi/migration/
│   ├── DocumentMigrationApplication.java     # Main Spring Boot application
│   ├── config/                                # Configuration classes
│   │   ├── S3Config.java                     # AWS S3 client configuration
│   │   ├── MigrationConfig.java              # Migration settings
│   │   └── PdfConfig.java                    # PDF conversion settings
│   ├── model/                                 # Entity and DTO classes
│   │   ├── DocHeader.java                    # DOCHEADER table entity
│   │   ├── Document.java                     # DOCUMENTS table entity
│   │   ├── DocumentMigration.java            # Migration tracking entity
│   │   └── DocumentGroup.java                # Document grouping DTO
│   ├── repository/                            # JPA repositories
│   │   ├── DocHeaderRepository.java
│   │   ├── DocumentRepository.java
│   │   └── DocumentMigrationRepository.java
│   ├── service/                               # Business logic
│   │   ├── DocumentGroupingService.java      # Groups documents by composite key
│   │   ├── PdfConversionService.java         # Converts TIF to PDF
│   │   ├── PdfMergeService.java              # Merges multiple PDFs
│   │   ├── S3UploadService.java              # Uploads to S3
│   │   └── MigrationOrchestratorService.java # Main orchestrator
│   └── controller/
│       └── MigrationController.java           # REST API endpoints
├── src/main/resources/
│   ├── application.yml                    # Application configuration (YAML)
│   └── schema.sql                         # Database schema for migration table
└── pom.xml                                    # Maven dependencies
```

## Setup Instructions

### 1. Database Setup

Run the schema.sql script to create the `DOCUMENT_MIGRATION` tracking table:

```sql
-- Execute in your database
SOURCE src/main/resources/schema.sql
```

### 2. Configure Application Properties

Edit `src/main/resources/application.yml`:

```yaml
# Database Configuration
spring:
  datasource:
    url: jdbc:sqlserver://your-server:1433;databaseName=YourDB
    username: your_username
    password: your_password

# AWS S3 Configuration
aws:
  s3:
    bucket-name: your-bucket-name
    region: us-east-1
    access-key: YOUR_ACCESS_KEY
    secret-key: YOUR_SECRET_KEY

# Migration Configuration
migration:
  dry-run: false  # Set to true for testing without actual upload
```

### 3. Build the Project

```bash
mvn clean package
```

### 4. Run the Application

```bash
mvn spring-boot:run
```

Or run the JAR:

```bash
java -jar target/document-migration-1.0.0.jar
```

## Usage

### REST API Endpoints

#### 1. Health Check
```bash
GET http://localhost:8080/api/migration/health
```

#### 2. Start Migration
```bash
POST http://localhost:8080/api/migration/start?skipExisting=true
```

**Parameters:**
- `skipExisting` (optional, default: true) - Skip already migrated documents

**Response:**
```json
{
  "status": "completed",
  "totalGroups": 150,
  "successCount": 148,
  "failureCount": 2,
  "successRate": "98.67%",
  "durationMs": 45230,
  "durationSeconds": 45.23
}
```

#### 3. Get Status
```bash
GET http://localhost:8080/api/migration/status
```

### Example cURL Commands

```bash
# Health check
curl http://localhost:8080/api/migration/health

# Start migration (skip existing)
curl -X POST "http://localhost:8080/api/migration/start?skipExisting=true"

# Start fresh migration (process all)
curl -X POST "http://localhost:8080/api/migration/start?skipExisting=false"
```

## Migration Process Flow

```
1. Load all document group metadata (TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID)
   - Fast query, no binary data loaded
   
2. Divide groups into batches (e.g., 100 groups per batch)
   - IMPORTANT: Batches by GROUPS, not individual records
   - Ensures complete groups are never split across batches
   
3. For each batch of groups:
   a. For each group in the batch:
      - Load COMPLETE group (all DOCHEADER + DOCUMENTS records)
      - Analyze file types and count (TIF vs PDF)
      
      - DECISION LOGIC:
        ├─ Single TIF file    → Upload as .tif (no conversion)
        ├─ Multiple TIFs      → Convert all to PDF + Merge → Single .pdf
        ├─ Single PDF         → Upload as .pdf (no processing)
        ├─ Multiple PDFs      → Upload each .pdf separately (NO MERGING)
        └─ Mixed TIF+PDF      → Convert TIFs + Upload all .pdf separately
      
      - Generate S3 key with appropriate extension and sequence
      - Upload to S3
      - Save metadata to DOCUMENT_MIGRATION table
      - Log success/failure
      
4. Generate migration summary report
```

### Why Different Processing for TIF vs PDF?

**TIF Files (Images):**
- Source system can have multi-page TIF documents split across multiple rows
- Example: 10-page scanned tax form = 10 TIF rows that should be one PDF
- **Action:** Merge multiple TIFs into single PDF

**PDF Files (Documents):**
- Each PDF is already a complete document (1:1 with DOCHEADER)
- PDFs are never "batched" or split across rows in source system
- **Action:** Upload each PDF individually, never merge

See [PROCESSING-LOGIC.md](PROCESSING-LOGIC.md) and [BATCH-PROCESSING-STRATEGY.md](BATCH-PROCESSING-STRATEGY.md) for details.

## Output Structure in S3

```
your-bucket/
  ├── 358143905/
  │   └── 2017/
  │       ├── 358143905_2017_Main_Tax_Form_I_6.pdf      # Multiple TIFs merged
  │       ├── 358143905_2017_Single_Scan_I_7.tif        # Single TIF kept as TIF
  │       ├── 358143905_2017_Letter_F_8.pdf             # Single PDF
  │       ├── 358143905_2017_Attachments_F_9_page1.pdf  # Multiple PDFs (separate)
  │       └── 358143905_2017_Attachments_F_9_page2.pdf  # Multiple PDFs (separate)
  ├── 320284074C/
  │   └── 2017/
  │       └── 320284074C_2017_Letter_F_2.pdf
  └── ...
```

**File Extensions:**
- `.tif` - Single TIF files uploaded without conversion
- `.pdf` - Converted TIFs (merged), single PDFs, or multiple PDFs (separate)

## Configuration Options

### Migration Settings

```yaml
migration:
  # Number of document GROUPS to process per batch (not individual records)
  # Each group is processed completely regardless of how many pages it has
  batch-size: 100
  enable-parallel-processing: false   # Enable parallel processing (future)
  max-threads: 10                     # Max concurrent threads (future)
  temp-dir: /tmp/migration            # Temporary file directory
  dry-run: false                      # Dry run mode (no actual upload)
```

**Important:** `batch-size` refers to the number of **document groups**, not individual DOCHEADER records. Each group is always processed completely.

### PDF Settings

```yaml
pdf:
  image-dpi: 300                 # DPI for image conversion
  compression-quality: 0.85      # PDF compression quality (0.0-1.0)
```

## Monitoring

Check migration results in the database:

```sql
-- Migration summary
SELECT 
    MIGRATION_STATUS,
    COUNT(*) AS COUNT,
    SUM(PAGE_COUNT) AS TOTAL_PAGES,
    SUM(FILE_SIZE_BYTES) / 1024 / 1024 AS TOTAL_SIZE_MB
FROM DOCUMENT_MIGRATION
GROUP BY MIGRATION_STATUS;

-- Recent migrations
SELECT TOP 10
    TAXID, TAXYEAR, DOCDESC, MIGRATION_STATUS, S3_KEY, CREATED_DATE
FROM DOCUMENT_MIGRATION
ORDER BY CREATED_DATE DESC;

-- Failed migrations
SELECT 
    TAXID, TAXYEAR, DOCDESC, ERROR_MESSAGE, CREATED_DATE
FROM DOCUMENT_MIGRATION
WHERE MIGRATION_STATUS = 'FAILED';
```

## Troubleshooting

### Common Issues

1. **Out of Memory Error**
   - Reduce `migration.batch-size`
   - Increase JVM heap: `java -Xmx4g -jar application.jar`

2. **S3 Upload Fails**
   - Verify AWS credentials
   - Check bucket permissions
   - Ensure bucket exists

3. **PDF Conversion Fails**
   - Check if TIF files are valid TIFF format
   - Verify ImageIO supports the image format
   - Check logs for specific errors

4. **Database Connection Issues**
   - Verify connection string
   - Check firewall/network settings
   - Ensure database driver is correct

## Logging
yml`:

```yaml
logging:
  level:
    com.civi.migration: 
logging.level.com.civi.migration=DEBUG  # Set to DEBUG for detailed logs
```

## Dependencies

Major dependencies:
- Spring Boot 3.2.5
- Apache PDFBox 3.0.2 (PDF manipulation)
- AWS SDK for Java 2.x (S3 operations)
- TwelveMonkeys ImageIO (TIFF support)
- Lombok (code generation)

## Support

For issues or questions, check the logs and refer to the requirements document at `migration-requirements.md`.

## License

Copyright © 2026 Civi. All rights reserved.
# civi-documents-migration-svc
