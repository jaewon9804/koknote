package com.koknote.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** 정리 노트. 여러 주차를 묶은 총정리도 저장한다. */
@Entity
public class Note {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    private Course course;

    @Column(nullable = false)
    private String weeks;

    @Column(nullable = false)
    private String title;

    @Lob
    @Column(nullable = false, length = 16_777_215)
    private String content;

    /** 이 노트를 대신하는 새 노트. 옛 노트는 지우지 않고 보통의 조회에서만 뺀다. */
    private Long replacedById;

    /** 녹음에서 자동으로 만든 노트면 그 녹음. 녹음을 지우면 함께 지운다. 직접 쓰거나 AI 가 저장한 노트는 비어 있다. */
    private Long sourceFileId;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected Note() {
    }

    public Note(Course course, List<Integer> weeks, String title, String content) {
        this.course = course;
        this.weeks = weeks.stream().map(String::valueOf).collect(Collectors.joining(","));
        this.title = title;
        this.content = content;
    }

    public void madeFrom(Long fileId) {
        this.sourceFileId = fileId;
    }

    public void replacedBy(Long noteId) {
        this.replacedById = noteId;
    }

    public Long getReplacedById() {
        return replacedById;
    }

    public Course getCourse() {
        return course;
    }

    public Long getId() {
        return id;
    }

    public List<Integer> getWeeks() {
        return Arrays.stream(weeks.split(",")).map(Integer::valueOf).toList();
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
