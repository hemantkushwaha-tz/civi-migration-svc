-- Migration Service Document Store Schema
-- PostgreSQL Database Schema for Migration Service

-- Create schema if not exists (optional)
CREATE SCHEMA IF NOT EXISTS public;

-- Drop table if exists (for development only)
-- DROP TABLE IF EXISTS document_store CASCADE;

-- Document Store Table
CREATE TABLE IF NOT EXISTS document_store (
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

-- Indexes for Performance
CREATE INDEX IF NOT EXISTS idx_document_store_tenant_user ON document_store(tenant_user_id);
CREATE INDEX IF NOT EXISTS idx_document_store_source_type ON document_store(source_type);
CREATE INDEX IF NOT EXISTS idx_document_store_source_ref ON document_store(source_reference_id);
CREATE INDEX IF NOT EXISTS idx_document_store_process_status ON document_store(process_status);
CREATE INDEX IF NOT EXISTS idx_document_store_fin_year ON document_store(fin_year);
CREATE INDEX IF NOT EXISTS idx_document_store_withholding_id ON document_store(withholding_id);
CREATE INDEX IF NOT EXISTS idx_document_store_parent_doc_id ON document_store(parent_document_id);
CREATE INDEX IF NOT EXISTS idx_document_store_s3_object ON document_store(s3_object_id);
CREATE INDEX IF NOT EXISTS idx_document_store_is_deleted ON document_store(is_deleted) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_document_store_created_date ON document_store(creation_date);

-- Composite indexes for common queries
CREATE INDEX IF NOT EXISTS idx_document_store_tenant_status ON document_store(tenant_user_id, process_status) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_document_store_source_type_year ON document_store(source_type, fin_year) WHERE is_deleted = FALSE;

-- Function to update last_modified_date
CREATE OR REPLACE FUNCTION update_modified_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.last_modified_date = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Trigger to automatically update last_modified_date
DROP TRIGGER IF EXISTS trg_document_store_modified ON document_store;
CREATE TRIGGER trg_document_store_modified
    BEFORE UPDATE ON document_store
    FOR EACH ROW
    EXECUTE FUNCTION update_modified_timestamp();

-- Comments
COMMENT ON TABLE document_store IS 'Document storage table for migration service - mirrors recon service structure';
COMMENT ON COLUMN document_store.id IS 'Primary key UUID';
COMMENT ON COLUMN document_store.fin_year IS 'Financial year';
COMMENT ON COLUMN document_store.tenant_user_id IS 'Tenant/User identifier';
COMMENT ON COLUMN document_store.source_type IS 'Type of document source (W2, W3, PAYMENT, etc.)';
COMMENT ON COLUMN document_store.source_reference_id IS 'Reference ID to source entity';
COMMENT ON COLUMN document_store.s3_object_id IS 'S3 object key/path';
COMMENT ON COLUMN document_store.process_status IS 'Processing status: PENDING, PROCESSING, COMPLETED, FAILED';
COMMENT ON COLUMN document_store.process_details IS 'JSON details about processing';
COMMENT ON COLUMN document_store.deletion_token IS 'Unique token for soft delete - allows unique constraints to work with deleted records';
