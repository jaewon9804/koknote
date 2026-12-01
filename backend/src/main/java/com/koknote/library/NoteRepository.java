package com.koknote.library;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NoteRepository extends JpaRepository<Note, Long> {

    List<Note> findByCourseOrderById(Course course);

    void deleteBySourceFileId(Long sourceFileId);
}
