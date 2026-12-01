package com.koknote.processing;

import com.koknote.KoknoteException;
import com.koknote.library.FileStatus;
import com.koknote.library.NoteRepository;
import com.koknote.library.SegmentRepository;
import com.koknote.library.SourceFile;
import com.koknote.library.SourceFileRepository;
import com.koknote.library.SourcePageRepository;
import com.koknote.upload.UploadTicketRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 파일과 거기서 만든 것(원본, 전사·쪽 글, 검색 색인, 자동 정리 노트, 업로드 주소)을 지운다. 되돌릴 수 없다.
 * 직접 쓰거나 AI 가 저장한 노트는 남긴다. AI 도구(MCP)에는 열지 않는다.
 */
@Service
public class RemovalService {

    private static final Logger log = LoggerFactory.getLogger(RemovalService.class);

    private final SourceFileRepository files;
    private final SegmentRepository segments;
    private final SourcePageRepository pages;
    private final NoteRepository notes;
    private final UploadTicketRepository tickets;
    private final AiClient ai;
    private final TransactionTemplate transaction;

    public RemovalService(SourceFileRepository files, SegmentRepository segments, SourcePageRepository pages,
                          NoteRepository notes, UploadTicketRepository tickets, AiClient ai,
                          TransactionTemplate transaction) {
        this.files = files;
        this.segments = segments;
        this.pages = pages;
        this.notes = notes;
        this.tickets = tickets;
        this.ai = ai;
        this.transaction = transaction;
    }

    public void delete(Long fileId) {
        Optional<String> stored = transaction.execute(status -> {
            SourceFile file = files.lockById(fileId)
                    .orElseThrow(() -> KoknoteException.notFound("없는 파일 ID: " + fileId));
            if (file.getStatus() == FileStatus.PROCESSING) {
                throw new KoknoteException(HttpStatus.CONFLICT, "처리 중인 파일은 처리가 끝난 뒤에 삭제할 수 있습니다.");
            }
            // 색인에도 전사와 본문이 들어 있으므로, 색인을 못 지우면 아무것도 지우지 않는다.
            try {
                ai.removeIndex(fileId);
            } catch (AiFailedException error) {
                throw new KoknoteException(HttpStatus.BAD_GATEWAY,
                        "검색 색인을 지우지 못해 삭제하지 않았습니다. " + error.getMessage());
            }
            segments.deleteByFileId(fileId);
            pages.deleteByFileId(fileId);
            notes.deleteBySourceFileId(fileId);
            tickets.deleteByFileId(fileId);
            files.delete(file);
            return Optional.ofNullable(file.getPath());
        });
        // 원본은 DB 삭제가 확정된 뒤에 지운다.
        stored.ifPresent(path -> {
            try {
                Files.deleteIfExists(Path.of(path));
            } catch (IOException error) {
                log.warn("파일 {} 의 원본을 지우지 못했습니다: {}", fileId, path, error);
            }
        });
    }
}
