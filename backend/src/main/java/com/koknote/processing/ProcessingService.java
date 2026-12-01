package com.koknote.processing;

import com.koknote.KoknoteException;
import com.koknote.library.FileKind;
import com.koknote.library.FileStatus;
import com.koknote.library.Folder;
import com.koknote.library.FolderRepository;
import com.koknote.library.LibraryService;
import com.koknote.library.Segment;
import com.koknote.library.SegmentRepository;
import com.koknote.library.SourceFile;
import com.koknote.library.SourceFileRepository;
import com.koknote.library.SourcePage;
import com.koknote.library.SourcePageRepository;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 업로드한 파일을 하나씩 처리한다. 자료를 먼저 처리해 그 용어를 녹음 전사에 쓴다. */
@Service
public class ProcessingService {

    /** 같이 올리는 자료가 도착할 시간. 이보다 오래 안 오면 녹음을 먼저 처리한다. */
    private static final Duration MATERIAL_WAIT = Duration.ofMinutes(3);
    private static final int MAX_TERMS = 50;
    private static final int MAX_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(ProcessingService.class);

    private final SourceFileRepository files;
    private final FolderRepository folders;
    private final SegmentRepository segments;
    private final SourcePageRepository pages;
    private final AiClient ai;
    private final TransactionTemplate transaction;

    private final LibraryService library;

    public ProcessingService(SourceFileRepository files, FolderRepository folders, SegmentRepository segments,
                             SourcePageRepository pages, AiClient ai, TransactionTemplate transaction,
                             LibraryService library) {
        this.library = library;
        this.files = files;
        this.folders = folders;
        this.segments = segments;
        this.pages = pages;
        this.ai = ai;
        this.transaction = transaction;
    }

    private record Indexing(long fileId, AiClient.IndexRequest request) {
    }

    private record Noting(long fileId, String fileName, String course, int week, List<AiClient.IndexUnit> segments) {
    }

    /** 처리할 파일이 있으면 하나 처리하고 true 를 돌려준다. */
    public boolean runNext() {
        SourceFile job = transaction.execute(status -> {
            Optional<SourceFile> next = pick().flatMap(file -> files.lockById(file.getId()));
            next.ifPresent(SourceFile::processing);
            return next.orElse(null);
        });
        if (job == null) {
            return indexNext() || noteNext();
        }
        try {
            if (job.getKind() == FileKind.MATERIAL) {
                parse(job);
            } else {
                transcribe(job);
            }
        } catch (RuntimeException error) {
            log.warn("파일 {} 처리 실패", job.getId(), error);
            String reason = error instanceof AiFailedException ? error.getMessage() : "처리 중 오류가 났습니다.";
            transaction.executeWithoutResult(status ->
                    files.findById(job.getId()).ifPresent(file -> file.failed(reason)));
        }
        return true;
    }

    /** 처리가 끝났지만 검색에 아직 없는 파일 하나를 색인한다. 실패하면 몇 번 더 시도한다. */
    private boolean indexNext() {
        Indexing job = transaction.execute(status -> files
                .findFirstByStatusAndIndexedFalseAndIndexAttemptsLessThanOrderById(FileStatus.DONE, MAX_ATTEMPTS)
                .map(this::indexing)
                .orElse(null));
        if (job == null) {
            return false;
        }
        try {
            ai.index(job.fileId(), job.request());
        } catch (RuntimeException error) {
            log.warn("파일 {} 색인 실패", job.fileId(), error);
            String reason = error instanceof AiFailedException ? error.getMessage() : "알 수 없는 오류";
            transaction.executeWithoutResult(status ->
                    files.findById(job.fileId()).ifPresent(file -> file.indexFailed(reason)));
            return false;
        }
        // 색인하는 동안 삭제한 파일이면 방금 넣은 조각을 다시 지운다.
        transaction.executeWithoutResult(status -> files.lockById(job.fileId())
                .ifPresentOrElse(SourceFile::indexed, () -> ai.removeIndex(job.fileId())));
        return true;
    }

    private Indexing indexing(SourceFile file) {
        boolean recording = file.getKind() == FileKind.RECORDING;
        List<AiClient.IndexUnit> units = recording
                ? segments.findByFileIdOrderByStartMs(file.getId()).stream()
                        .map(s -> new AiClient.IndexUnit(s.getStartMs(), s.getEndMs(), s.getContent()))
                        .toList()
                : pages.findByFileIdOrderByPageNo(file.getId()).stream()
                        .map(p -> new AiClient.IndexUnit(p.getPageNo(), p.getPageNo(), p.getContent()))
                        .toList();
        Folder folder = file.getFolder();
        String week = folder.getWeek() == Folder.COMMON_WEEK ? "공통" : folder.getWeek() + "주차";
        String title = folder.getCourse().getName() + " " + week + " · " + file.getName();
        String suffix = file.getName().substring(file.getName().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return new Indexing(file.getId(),
                new AiClient.IndexRequest(recording ? "recording" : "material", suffix, title, units));
    }

    /** 색인까지 끝난 녹음 하나의 정리 노트를 만든다. 시험 범위를 모을 때 이 노트를 쓴다. */
    private boolean noteNext() {
        Noting job = transaction.execute(status -> files
                .findFirstByKindAndIndexedTrueAndNotedFalseAndNoteAttemptsLessThanOrderById(
                        FileKind.RECORDING, MAX_ATTEMPTS)
                .map(file -> new Noting(file.getId(), file.getName(), file.getFolder().getCourse().getName(),
                        file.getFolder().getWeek(), indexing(file).request().units()))
                .orElse(null));
        if (job == null) {
            return false;
        }
        try {
            String markdown = job.segments().isEmpty() ? "" : ai.writeNote(job.segments());
            // 노트를 만드는 동안 삭제한 녹음이면 저장하지 않는다.
            transaction.executeWithoutResult(status -> files.lockById(job.fileId()).ifPresent(file -> {
                if (markdown != null && !markdown.isBlank()) {
                    library.saveAutoNote(job.fileId(), job.course(), job.week(),
                            job.fileName() + " 자동 정리", markdown);
                }
                file.noted();
            }));
        } catch (RuntimeException error) {
            log.warn("파일 {} 정리 실패", job.fileId(), error);
            String reason = error instanceof AiFailedException ? error.getMessage() : "알 수 없는 오류";
            transaction.executeWithoutResult(status ->
                    files.findById(job.fileId()).ifPresent(file -> file.noteFailed(reason)));
            return false;
        }
        return true;
    }

    /** 처리 도중 서버가 꺼진 파일. 자동으로 다시 부르면 비용이 두 번 들 수 있어 사용자에게 맡긴다. */
    public void failInterrupted() {
        transaction.executeWithoutResult(status -> files.findByStatusOrderById(FileStatus.PROCESSING)
                .forEach(file -> file.failed("서버가 다시 시작되어 중단됐습니다. 다시 시도해 주세요.")));
    }

    public void retry(Long fileId) {
        transaction.executeWithoutResult(status -> {
            SourceFile file = files.findById(fileId)
                    .orElseThrow(() -> KoknoteException.notFound("없는 파일 ID: " + fileId));
            if (file.getStatus() != FileStatus.FAILED || file.getPath() == null) {
                throw KoknoteException.badRequest("실패한 파일만 다시 시도할 수 있습니다.");
            }
            file.uploaded(file.getPath());
        });
    }

    private Optional<SourceFile> pick() {
        List<SourceFile> waiting = files.findByStatusOrderById(FileStatus.UPLOADED);
        return waiting.stream()
                .filter(file -> file.getKind() == FileKind.MATERIAL)
                .findFirst()
                .or(() -> waiting.stream().filter(file -> !expectsMaterial(file.getFolder())).findFirst());
    }

    private boolean expectsMaterial(Folder folder) {
        return files.existsByFolderInAndKindAndStatusAndCreatedAtAfter(
                related(folder), FileKind.MATERIAL, FileStatus.WAITING_UPLOAD, Instant.now().minus(MATERIAL_WAIT));
    }

    /** 이 주차 폴더와 과목 공통 폴더. */
    private List<Folder> related(Folder folder) {
        List<Folder> found = new ArrayList<>(List.of(folder));
        folders.findByCourseAndWeek(folder.getCourse(), Folder.COMMON_WEEK)
                .filter(common -> !common.getId().equals(folder.getId()))
                .ifPresent(found::add);
        return found;
    }

    private void parse(SourceFile file) {
        List<AiClient.ParsedPage> parsed = ai.parse(Path.of(file.getPath()));
        transaction.executeWithoutResult(status -> {
            pages.deleteByFileId(file.getId());
            pages.saveAll(parsed.stream()
                    .map(page -> new SourcePage(file.getId(), page.number(), page.text()))
                    .toList());
            files.findById(file.getId()).orElseThrow().done(null);
        });
    }

    private void transcribe(SourceFile file) {
        List<String> terms = terms(file.getFolder());
        List<AiClient.TranscribedSegment> result = ai.transcribe(Path.of(file.getPath()), terms);
        transaction.executeWithoutResult(status -> {
            segments.deleteByFileId(file.getId());
            segments.saveAll(result.stream()
                    .map(s -> new Segment(file.getId(), s.startMs(), s.endMs(), s.text()))
                    .toList());
            files.findById(file.getId()).orElseThrow().done(String.join(",", terms));
        });
    }

    /** 이번 주 자료의 용어를 먼저 고르고, 남는 자리는 과목 공통 자료로 채운다. 자료가 없으면 빈 목록이다. */
    private List<String> terms(Folder folder) {
        Set<String> chosen = new LinkedHashSet<>();
        for (Folder source : related(folder)) {
            if (chosen.size() >= MAX_TERMS) {
                break;
            }
            List<String> documents = transaction.execute(status -> texts(source));
            if (documents.isEmpty()) {
                continue;
            }
            List<String> background = transaction.execute(status ->
                    folders.findByCourseOrderByWeek(source.getCourse()).stream()
                            .filter(other -> !other.getId().equals(source.getId()))
                            .flatMap(other -> texts(other).stream())
                            .toList());
            chosen.addAll(ai.selectTerms(documents, background));
        }
        return chosen.stream().limit(MAX_TERMS).toList();
    }

    private List<String> texts(Folder folder) {
        return files.findByFolderOrderById(folder).stream()
                .filter(file -> file.getKind() == FileKind.MATERIAL && file.getStatus() == FileStatus.DONE)
                .map(file -> String.join("\n", pages.findByFileIdOrderByPageNo(file.getId()).stream()
                        .map(SourcePage::getContent)
                        .toList()))
                .toList();
    }
}
