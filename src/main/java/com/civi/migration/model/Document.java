package com.civi.migration.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Entity
@Table(name = "DOCUMENTS")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Document {

    @Id
    @Column(name = "DOCID")
    private Long docId;

    @Basic(fetch = FetchType.EAGER)
    @Column(name = "DOCIMAGE")
    private byte[] docImage;

    @Column(name = "ANNOTATION", length = 500)
    private String annotation;

    @Column(name = "FILETYPE", length = 50)
    private String fileType;

    @Column(name = "FILEEXT", length = 10)
    private String fileExt;
}
