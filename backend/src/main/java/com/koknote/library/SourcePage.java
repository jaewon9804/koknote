package com.koknote.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** 자료의 한 쪽(노트북은 한 셀, 글 파일은 줄 묶음). */
@Entity
@Table(indexes = @Index(columnList = "fileId, pageNo"))
public class SourcePage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long fileId;

    private int pageNo;

    @Lob
    @Column(nullable = false, length = 16_777_215)
    private String content;

    protected SourcePage() {
    }

    public SourcePage(Long fileId, int pageNo, String content) {
        this.fileId = fileId;
        this.pageNo = pageNo;
        this.content = content;
    }

    public int getPageNo() {
        return pageNo;
    }

    public String getContent() {
        return content;
    }
}
