package com.koknote.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.time.Instant;

/** 업로드한 녹음 또는 자료 한 개. */
@Entity
public class SourceFile {

    private static final int MESSAGE_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    private Folder folder;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FileKind kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FileStatus status = FileStatus.WAITING_UPLOAD;

    @Column(length = MESSAGE_LENGTH)
    private String message;

    private String path;

    /** 전사할 때 부스팅에 쓴 용어(쉼표로 구분). */
    @Column(length = 4000)
    private String terms;

    /** 검색 색인에 반영했는지. 색인은 다시 만들 수 있어 실패해도 파일 처리는 성공으로 본다. */
    private boolean indexed;

    private int indexAttempts;

    /** 녹음의 정리 노트를 만들었는지. 노트도 다시 만들 수 있어 실패해도 파일 처리는 성공으로 본다. */
    private boolean noted;

    private int noteAttempts;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected SourceFile() {
    }

    public SourceFile(Folder folder, String name, FileKind kind) {
        this.folder = folder;
        this.name = name;
        this.kind = kind;
    }

    public void uploaded(String storedPath) {
        this.path = storedPath;
        this.status = FileStatus.UPLOADED;
        this.message = null;
        this.indexed = false;
        this.indexAttempts = 0;
        this.noted = false;
        this.noteAttempts = 0;
    }

    public void processing() {
        this.status = FileStatus.PROCESSING;
        this.message = null;
    }

    public void done(String usedTerms) {
        this.terms = usedTerms;
        this.status = FileStatus.DONE;
    }

    public void indexed() {
        this.indexed = true;
        this.message = null;
    }

    public void indexFailed(String reason) {
        this.indexAttempts++;
        this.message = "검색 준비에 실패했습니다: " + reason;
    }

    public void noted() {
        this.noted = true;
        this.message = null;
    }

    public void noteFailed(String reason) {
        this.noteAttempts++;
        this.message = "정리 노트를 만들지 못했습니다: " + reason;
    }

    public boolean isIndexed() {
        return indexed;
    }

    public void failed(String reason) {
        this.status = FileStatus.FAILED;
        this.message = reason == null || reason.length() <= MESSAGE_LENGTH ? reason : reason.substring(0, MESSAGE_LENGTH);
    }

    public Long getId() {
        return id;
    }

    public Folder getFolder() {
        return folder;
    }

    public String getName() {
        return name;
    }

    public FileKind getKind() {
        return kind;
    }

    public FileStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public String getPath() {
        return path;
    }

    public String getTerms() {
        return terms;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
