package com.koknote.library;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface SourceFileRepository extends JpaRepository<SourceFile, Long> {

    List<SourceFile> findByFolderOrderById(Folder folder);

    /** 처리 결과를 저장하는 쪽과 삭제가 겹치지 않도록 파일 행을 잠그고 읽는다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from SourceFile f where f.id = ?1")
    Optional<SourceFile> lockById(Long id);

    List<SourceFile> findByStatusOrderById(FileStatus status);

    Optional<SourceFile> findFirstByStatusAndIndexedFalseAndIndexAttemptsLessThanOrderById(
            FileStatus status, int attempts);

    Optional<SourceFile> findFirstByKindAndIndexedTrueAndNotedFalseAndNoteAttemptsLessThanOrderById(
            FileKind kind, int attempts);

    long countByKindAndCreatedAtAfterAndStatusNot(FileKind kind, Instant after, FileStatus status);

    boolean existsByFolderInAndKindAndStatusAndCreatedAtAfter(
            List<Folder> folders, FileKind kind, FileStatus status, Instant after);
}
