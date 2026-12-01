package com.koknote.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 전사 원문의 한 구간. 교정 기능이 생겨도 원문은 바꾸지 않는다. */
@Entity
@Table(indexes = @Index(columnList = "fileId, startMs"))
public class Segment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long fileId;

    private long startMs;
    private long endMs;

    @Column(nullable = false, length = 4000)
    private String content;

    protected Segment() {
    }

    public Segment(Long fileId, long startMs, long endMs, String content) {
        this.fileId = fileId;
        this.startMs = startMs;
        this.endMs = endMs;
        this.content = content;
    }

    public long getStartMs() {
        return startMs;
    }

    public long getEndMs() {
        return endMs;
    }

    public String getContent() {
        return content;
    }
}
