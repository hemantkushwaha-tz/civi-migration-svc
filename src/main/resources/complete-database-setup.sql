-- ============================================
-- Document Migration - Complete Database Setup
-- ============================================
-- This script creates all source and destination tables
-- for the document migration application
-- Database: PostgreSQL
-- ============================================

-- Drop tables if they exist (for clean setup)
DROP TABLE IF EXISTS DOCUMENT_MIGRATION CASCADE;
DROP TABLE IF EXISTS document_store CASCADE;
DROP TABLE IF EXISTS DOCUMENTS CASCADE;
DROP TABLE IF EXISTS DOCHEADER CASCADE;

-- ============================================
-- SECTION 1: SOURCE TABLES
-- ============================================

-- --------------------------------------------
-- 1.1 DOCHEADER Table (Source)
-- Contains document metadata and grouping information
-- --------------------------------------------
CREATE TABLE DOCHEADER (
    DOCID BIGINT PRIMARY KEY,
    DOCDB INTEGER,
    TAXID VARCHAR(50) NOT NULL,
    TAXYEAR VARCHAR(10),
    CITYID INTEGER,
    BATCHID INTEGER,
    BATCHSEQ INTEGER,
    DOCDATE TIMESTAMP,
    DOCDESC VARCHAR(255),
    DOCTYPE VARCHAR(10),
    FILENAME VARCHAR(500),
    FILETYPE VARCHAR(50),
    COMMENT VARCHAR(500),
    FILEEXT VARCHAR(10),
    DOCSTATUS VARCHAR(20)
);

-- Indexes for source table queries
CREATE INDEX idx_docheader_taxid ON DOCHEADER(TAXID);
CREATE INDEX idx_docheader_group_key ON DOCHEADER(TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID);
CREATE INDEX idx_docheader_batchid ON DOCHEADER(BATCHID);
CREATE INDEX idx_docheader_taxyear ON DOCHEADER(TAXYEAR);

COMMENT ON TABLE DOCHEADER IS 'Source table: Document metadata and grouping information';
COMMENT ON COLUMN DOCHEADER.DOCID IS 'Unique document identifier (links to DOCUMENTS table)';
COMMENT ON COLUMN DOCHEADER.TAXID IS 'Tax ID - groups related documents together';
COMMENT ON COLUMN DOCHEADER.TAXYEAR IS 'Tax year (e.g., 2017)';
COMMENT ON COLUMN DOCHEADER.BATCHID IS 'Batch processing identifier';
COMMENT ON COLUMN DOCHEADER.BATCHSEQ IS 'Sequence number within batch (for page ordering)';
COMMENT ON COLUMN DOCHEADER.DOCDESC IS 'Document description';
COMMENT ON COLUMN DOCHEADER.DOCTYPE IS 'Document type code (I=Image, F=File)';
COMMENT ON COLUMN DOCHEADER.FILETYPE IS 'File type identifier (TIF, PDF)';
COMMENT ON COLUMN DOCHEADER.FILEEXT IS 'File extension (TIF, PDF)';

-- --------------------------------------------
-- 1.2 DOCUMENTS Table (Source)
-- Contains the actual binary document data (BLOB)
-- --------------------------------------------
CREATE TABLE DOCUMENTS (
    DOCID BIGINT PRIMARY KEY,
    DOCIMAGE BYTEA NOT NULL,  -- PostgreSQL BLOB type
    ANNOTATION VARCHAR(500),
    FILETYPE VARCHAR(50),
    FILEEXT VARCHAR(10),
    
    -- Foreign key to DOCHEADER
    CONSTRAINT fk_documents_docheader FOREIGN KEY (DOCID) 
        REFERENCES DOCHEADER(DOCID) ON DELETE CASCADE
);

CREATE INDEX idx_documents_filetype ON DOCUMENTS(FILETYPE);

COMMENT ON TABLE DOCUMENTS IS 'Source table: Binary document data (images/PDFs stored as BLOBs)';
COMMENT ON COLUMN DOCUMENTS.DOCID IS 'Links to DOCHEADER.DOCID';
COMMENT ON COLUMN DOCUMENTS.DOCIMAGE IS 'Binary data (BLOB) - actual document image/PDF content';
COMMENT ON COLUMN DOCUMENTS.ANNOTATION IS 'Document annotations/notes';


-- ============================================
-- SECTION 2: DESTINATION TABLES
-- ============================================

-- --------------------------------------------
-- 2.1 document_store Table (Destination)
-- Stores metadata for documents uploaded to S3
-- --------------------------------------------
CREATE TABLE document_store (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    
    -- Business Fields
    fin_year BIGINT,
    tenant_user_id VARCHAR(50) NOT NULL,
    source_type VARCHAR(50) NOT NULL,
    source_reference_id UUID,
    
    -- File Information
    original_file_name VARCHAR(255),
    s3_bucket_id VARCHAR(255),
    s3_object_id VARCHAR(1024),
    s3_version_id VARCHAR(100),
    file_size BIGINT,
    checksum VARCHAR(128),
    
    -- Relationships
    withholding_id UUID,
    parent_document_id UUID,
    
    -- Processing Status
    process_status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    process_details JSONB,
    processed_at TIMESTAMP,
    
    -- Audit Fields
    creation_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_modified_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by VARCHAR(255),
    modified_by VARCHAR(255),
    
    -- Soft Delete
    is_active BOOLEAN DEFAULT TRUE,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    remarks TEXT,
    
    -- Versioning
    version INTEGER DEFAULT 0,
    deletion_token VARCHAR(255) NOT NULL DEFAULT 'N/A',
    
    -- Constraints
    CONSTRAINT chk_process_status CHECK (process_status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    CONSTRAINT chk_source_type CHECK (source_type IN ('W2', 'W3', 'PAYMENT', 'INDIVIDUAL', 'BUSINESS', 'OTHER'))
);

-- Indexes for document_store table
CREATE INDEX idx_document_store_tenant_user ON document_store(tenant_user_id);
CREATE INDEX idx_document_store_source_type ON document_store(source_type);
CREATE INDEX idx_document_store_source_ref ON document_store(source_reference_id);
CREATE INDEX idx_document_store_process_status ON document_store(process_status);
CREATE INDEX idx_document_store_fin_year ON document_store(fin_year);
CREATE INDEX idx_document_store_withholding_id ON document_store(withholding_id);
CREATE INDEX idx_document_store_parent_doc_id ON document_store(parent_document_id);
CREATE INDEX idx_document_store_s3_object ON document_store(s3_object_id);
CREATE INDEX idx_document_store_is_deleted ON document_store(is_deleted) WHERE is_deleted = FALSE;
CREATE INDEX idx_document_store_created_date ON document_store(creation_date);
CREATE INDEX idx_document_store_tenant_status ON document_store(tenant_user_id, process_status) WHERE is_deleted = FALSE;
CREATE INDEX idx_document_store_source_type_year ON document_store(source_type, fin_year) WHERE is_deleted = FALSE;

COMMENT ON TABLE document_store IS 'Destination table: Document metadata for S3-stored files';
COMMENT ON COLUMN document_store.s3_object_id IS 'S3 object key/path';
COMMENT ON COLUMN document_store.process_status IS 'Processing status: PENDING, PROCESSING, COMPLETED, FAILED';

-- --------------------------------------------
-- 2.2 DOCUMENT_MIGRATION Table (Tracking)
-- Tracks migration progress and results
-- --------------------------------------------
CREATE TABLE DOCUMENT_MIGRATION (
    MIGRATION_ID BIGSERIAL PRIMARY KEY,
    TAXID VARCHAR(50) NOT NULL,
    TAXYEAR VARCHAR(10),
    DOCDESC VARCHAR(255),
    DOCTYPE VARCHAR(10),
    BATCHID INTEGER,
    SOURCE_DOCIDS VARCHAR(1000),  -- Comma-separated list of source DOCIDs
    PAGE_COUNT INTEGER,
    DOCUMENT_COUNT INTEGER,  -- Number of documents/pages clubbed together
    PROCESSING_TIME_MS BIGINT,  -- Processing time in milliseconds
    S3_BUCKET VARCHAR(255),
    S3_KEY VARCHAR(500),
    S3_URL VARCHAR(1000),
    FILE_SIZE_BYTES BIGINT,
    ORIGINAL_FILETYPE VARCHAR(50),
    MIGRATION_STATUS VARCHAR(20),  -- PENDING, PROCESSING, COMPLETED, FAILED
    ERROR_MESSAGE TEXT,
    CREATED_DATE TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CREATED_BY VARCHAR(100),
    
    -- Indexes for tracking queries
    CONSTRAINT chk_migration_status CHECK (MIGRATION_STATUS IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_migration_taxid ON DOCUMENT_MIGRATION(TAXID);
CREATE INDEX idx_migration_status ON DOCUMENT_MIGRATION(MIGRATION_STATUS);
CREATE INDEX idx_migration_group_key ON DOCUMENT_MIGRATION(TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID);
CREATE INDEX idx_migration_created_date ON DOCUMENT_MIGRATION(CREATED_DATE);

COMMENT ON TABLE DOCUMENT_MIGRATION IS 'Tracking table: Records migration progress and results';
COMMENT ON COLUMN DOCUMENT_MIGRATION.SOURCE_DOCIDS IS 'Comma-separated list of source DOCIDs that were grouped and migrated';
COMMENT ON COLUMN DOCUMENT_MIGRATION.PAGE_COUNT IS 'Number of pages in the migrated document';


-- ============================================
-- SECTION 3: TRIGGERS AND FUNCTIONS
-- ============================================

-- Function to update last_modified_date
CREATE OR REPLACE FUNCTION update_modified_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.last_modified_date = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Trigger for document_store
DROP TRIGGER IF EXISTS trg_document_store_modified ON document_store;
CREATE TRIGGER trg_document_store_modified
    BEFORE UPDATE ON document_store
    FOR EACH ROW
    EXECUTE FUNCTION update_modified_timestamp();


-- ============================================
-- SECTION 4: SAMPLE DATA
-- ============================================
-- Sample data for testing the migration application
-- This represents typical source data patterns based on real examples
--
-- ⚠️ IMPORTANT NOTE ABOUT BINARY DATA:
-- The sample data below contains only FILE TYPE HEADERS (magic bytes) for demonstration.
-- These are NOT complete valid TIF/PDF files and will FAIL during actual conversion.
--
-- For REAL TESTING with file conversion, you need to:
-- 1. Replace DOCIMAGE data with complete binary TIF/PDF files
-- 2. Use tools like pg_dump with large objects or file_fdw to load real files
-- 3. Or use application code to INSERT actual file binary data
--
-- Current sample data is useful for:
-- ✅ Testing file type detection (TIF vs PDF)
-- ✅ Testing grouping logic
-- ✅ Testing database schema
-- ✅ Testing migration workflow (will fail at conversion step with clear errors)
--
-- For production or real conversion testing:
-- ❌ These 4-byte headers will fail during TIF → PDF conversion
-- ❌ PDF validation will fail for 7-byte headers
-- ============================================

-- Sample Group 1: Single TIF image (Single-page scanned document)
INSERT INTO DOCHEADER (DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS)
VALUES 
(8, 0, '320284074C', '2017', 0, 2, 1, '2018-12-04 08:00:00', 'Letter', 'F', 'L:\\CH-TX-HP680\\Berman.pdf', 'PDF', 'Returned Mail', 'PDF', '');

INSERT INTO DOCUMENTS (DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT)
VALUES 
(8, E'\\x255044462D312E34'::bytea, NULL, 'PDF', 'PDF');  -- PDF header only (NOT a complete PDF)


-- Sample Group 2: Multiple TIF images (Multi-page scanned tax form - should be merged into single PDF)
INSERT INTO DOCHEADER (DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS)
VALUES 
(49, 0, '358143905', '2017', 0, 6, 1, '2018-12-13 10:30:00', 'Main Tax Form', 'I', '', 'TIF', '', 'TIF', ''),
(50, 0, '358143905', '2017', 0, 6, 2, '2018-12-13 10:30:00', 'Main Tax Form', 'I', '', 'TIF', '', 'TIF', '');

INSERT INTO DOCUMENTS (DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT)
VALUES 
(49, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF'),  -- TIF header only (NOT a complete TIF image)
(50, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF');  -- TIF header only (NOT a complete TIF image)


-- Sample Group 3: Single PDF (Complete document upload as-is)
INSERT INTO DOCHEADER (DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS)
VALUES 
(9, 0, '200544634C', '2017', 0, 2, 2, '2018-12-04 08:15:00', 'Letter', 'F', 'L:\\CH-TX-HP680\\Cox Financial.pdf', 'PDF', 'Returned Mail', 'PDF', '');

INSERT INTO DOCUMENTS (DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT)
VALUES 
(9, E'\\x255044462D312E34'::bytea, NULL, 'PDF', 'PDF');  -- PDF header only


-- Sample Group 4: Another single PDF
INSERT INTO DOCHEADER (DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS)
VALUES 
(10, 0, '262985608P', '2017', 0, 2, 3, '2018-12-04 09:00:00', 'Correspondence from TP', 'F', 'C:\\Users\\lehntm\\Desktop\\Email.pdf', 'PDF', 'EMAIL', 'PDF', '');

INSERT INTO DOCUMENTS (DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT)
VALUES 
(10, E'\\x255044462D312E34'::bytea, NULL, 'PDF', 'PDF');  -- PDF header only


-- Sample Group 5: Same TAXID, different document type (Supporting Documents)
INSERT INTO DOCHEADER (DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS)
VALUES 
(51, 0, '358143905', '2017', 0, 7, 1, '2018-12-13 11:00:00', 'Supporting Documents', 'I', '', 'TIF', '', 'TIF', ''),
(52, 0, '358143905', '2017', 0, 7, 2, '2018-12-13 11:00:00', 'Supporting Documents', 'I', '', 'TIF', '', 'TIF', ''),
(53, 0, '358143905', '2017', 0, 7, 3, '2018-12-13 11:00:00', 'Supporting Documents', 'I', '', 'TIF', '', 'TIF', '');

INSERT INTO DOCUMENTS (DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT)
VALUES 
(51, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF'),  -- TIF header only (will FAIL conversion)
(52, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF'),  -- TIF header only (will FAIL conversion)
(53, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF');  -- TIF header only (will FAIL conversion)


-- Sample Group 6: Different year for same TAXID (demonstrates year separation)
INSERT INTO DOCHEADER (DOCID, DOCDB, TAXID, TAXYEAR, CITYID, BATCHID, BATCHSEQ, DOCDATE, DOCDESC, DOCTYPE, FILENAME, FILETYPE, COMMENT, FILEEXT, DOCSTATUS)
VALUES 
(100, 0, '358143905', '2016', 0, 1, 1, '2017-11-20 14:00:00', 'Main Tax Form', 'I', '', 'TIF', '', 'TIF', ''),
(101, 0, '358143905', '2016', 0, 1, 2, '2017-11-20 14:00:00', 'Main Tax Form', 'I', '', 'TIF', '', 'TIF', '');

INSERT INTO DOCUMENTS (DOCID, DOCIMAGE, ANNOTATION, FILETYPE, FILEEXT)
VALUES 
(100, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF'),  -- TIF header only (will FAIL conversion)
(101, E'\\x49492A00'::bytea, NULL, 'TIF', 'TIF');  -- TIF header only (will FAIL conversion)


-- ============================================
-- SECTION 5: VERIFICATION QUERIES
-- ============================================
-- These queries help verify the setup

-- Count records in each table
DO $$
BEGIN
    RAISE NOTICE 'Database Setup Complete!';
    RAISE NOTICE '========================';
    RAISE NOTICE 'DOCHEADER records: %', (SELECT COUNT(*) FROM DOCHEADER);
    RAISE NOTICE 'DOCUMENTS records: %', (SELECT COUNT(*) FROM DOCUMENTS);
    RAISE NOTICE 'document_store records: %', (SELECT COUNT(*) FROM document_store);
    RAISE NOTICE 'DOCUMENT_MIGRATION records: %', (SELECT COUNT(*) FROM DOCUMENT_MIGRATION);
END $$;

-- ============================================
-- SECTION 6: USEFUL QUERIES FOR TESTING
-- ============================================

-- Query to see document groups (preview what will be migrated together)
COMMENT ON COLUMN DOCHEADER.DOCID IS '
-- Example Query: VIEW DOCUMENT GROUPS
SELECT 
    CONCAT(TAXID, ''_'', TAXYEAR, ''_'', DOCDESC, ''_'', DOCTYPE, ''_'', BATCHID) as group_key,
    TAXID,
    TAXYEAR,
    DOCDESC,
    DOCTYPE,
    BATCHID,
    COUNT(*) as page_count,
    STRING_AGG(DOCID::TEXT, '','') as doc_ids,
    STRING_AGG(DISTINCT FILEEXT, '','') as file_types
FROM DOCHEADER
GROUP BY TAXID, TAXYEAR, DOCDESC, DOCTYPE, BATCHID
ORDER BY TAXID, TAXYEAR, BATCHID;
';

-- ============================================
-- END OF SCRIPT
-- ============================================
