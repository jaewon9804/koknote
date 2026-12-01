package com.koknote.library;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SegmentRepository extends JpaRepository<Segment, Long> {

    List<Segment> findByFileIdOrderByStartMs(Long fileId);

    Optional<Segment> findFirstByFileIdOrderByEndMsDesc(Long fileId);

    void deleteByFileId(Long fileId);
}
