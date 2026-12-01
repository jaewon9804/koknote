package com.koknote.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** 과목 안의 주차 폴더. 주차 0 은 과목 공통 자료다. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"course_id", "week_no"}))
public class Folder {

    public static final int COMMON_WEEK = 0;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    private Course course;

    @Column(name = "week_no", nullable = false)
    private int week;

    protected Folder() {
    }

    public Folder(Course course, int week) {
        this.course = course;
        this.week = week;
    }

    public Long getId() {
        return id;
    }

    public Course getCourse() {
        return course;
    }

    public int getWeek() {
        return week;
    }
}
