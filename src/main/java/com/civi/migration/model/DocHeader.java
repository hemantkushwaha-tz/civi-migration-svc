package com.civi.migration.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "DOCHEADER")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DocHeader {

    @Id
    @Column(name = "DOCID")
    private Long docId;

    @Column(name = "DOCDB")
    private Integer docDb;

    @Column(name = "TAXID", length = 50)
    private String taxId;

    @Column(name = "TAXYEAR", length = 10)
    private String taxYear;

    @Column(name = "CITYID")
    private Integer cityId;

    @Column(name = "BATCHID")
    private Integer batchId;

    @Column(name = "BATCHSEQ")
    private Integer batchSeq;

    @Column(name = "DOCDATE")
    private LocalDateTime docDate;

    @Column(name = "DOCDESC", length = 255)
    private String docDesc;

    @Column(name = "DOCTYPE", length = 10)
    private String docType;

    @Column(name = "FILENAME", length = 500)
    private String filename;

    @Column(name = "FILETYPE", length = 50)
    private String fileType;

    @Column(name = "COMMENT", length = 500)
    private String comment;

    @Column(name = "FILEEXT", length = 10)
    private String fileExt;

    @Column(name = "DOCSTATUS", length = 20)
    private String docStatus;
}
