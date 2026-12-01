package com.koknote.library;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FolderRepository extends JpaRepository<Folder, Long> {

    Optional<Folder> findByCourseAndWeek(Course course, int week);

    List<Folder> findByCourseOrderByWeek(Course course);
}
