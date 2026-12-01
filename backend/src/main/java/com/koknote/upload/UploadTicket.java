package com.koknote.upload;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;

/** 한 번만, 정해진 시간 안에만 쓸 수 있는 업로드 주소. 토큰 원문 대신 해시를 저장한다. */
@Entity
public class UploadTicket {

    @Id
    @Column(length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Long fileId;

    @Column(nullable = false)
    private Instant expiresAt;

    private boolean used;

    protected UploadTicket() {
    }

    public UploadTicket(String tokenHash, Long fileId, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.fileId = fileId;
        this.expiresAt = expiresAt;
    }

    public Long getFileId() {
        return fileId;
    }
}
