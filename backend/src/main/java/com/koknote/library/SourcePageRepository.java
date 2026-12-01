package com.koknote.library;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SourcePageRepository extends JpaRepository<SourcePage, Long> {

    List<SourcePage> findByFileIdOrderByPageNo(Long fileId);

    Optional<SourcePage> findFirstByFileIdOrderByPageNo(Long fileId);

    void deleteByFileId(Long fileId);
}
