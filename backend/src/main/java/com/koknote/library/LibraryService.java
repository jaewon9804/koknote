package com.koknote.library;

import com.koknote.KoknoteException;
import com.koknote.library.Views.CourseView;
import com.koknote.library.Views.FileView;
import com.koknote.library.Views.FolderView;
import com.koknote.library.Views.NoteView;
import com.koknote.library.Views.PageView;
import com.koknote.library.Views.Scope;
import com.koknote.library.Views.SearchableFile;
import com.koknote.library.Views.SegmentView;
import com.koknote.library.Views.Slice;
import com.koknote.library.Views.StoredFile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class LibraryService {

    /** 한 번에 돌려주는 글자 수 상한. MCP 클라이언트는 너무 긴 도구 결과를 받지 못한다. */
    static final int MAX_SLICE_CHARS = 12_000;
    private static final int MAX_WEEK = 30;
    private static final int PREVIEW_CHARS = 120;
    /** AI 서버가 글 파일을 나누는 줄 수와 같아야 한다. */
    private static final int LINES_PER_PAGE = 60;

    private final CourseRepository courses;
    private final FolderRepository folders;
    private final SourceFileRepository files;
    private final SegmentRepository segments;
    private final SourcePageRepository pages;
    private final NoteRepository notes;

    public LibraryService(CourseRepository courses, FolderRepository folders, SourceFileRepository files,
                          SegmentRepository segments, SourcePageRepository pages, NoteRepository notes) {
        this.courses = courses;
        this.folders = folders;
        this.files = files;
        this.segments = segments;
        this.pages = pages;
        this.notes = notes;
    }

    /** 이미 있는 폴더면 그대로 돌려준다. */
    public FolderView createFolder(String courseName, int week) {
        String name = courseName == null ? "" : courseName.strip();
        if (name.isEmpty() || name.length() > 100) {
            throw KoknoteException.badRequest("과목 이름은 1~100자로 입력하세요.");
        }
        checkWeek(week);
        Course course = courses.findByName(name).orElseGet(() -> courses.save(new Course(name)));
        Folder folder = folders.findByCourseAndWeek(course, week)
                .orElseGet(() -> folders.save(new Folder(course, week)));
        return view(folder);
    }

    @Transactional(readOnly = true)
    public List<CourseView> list(String courseName) {
        List<Course> found = courseName == null || courseName.isBlank()
                ? courses.findAllByOrderByName()
                : List.of(course(courseName));
        return found.stream()
                .map(course -> new CourseView(course.getName(),
                        folders.findByCourseOrderByWeek(course).stream().map(this::view).toList()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Slice transcript(Long fileId, Integer fromMinute, Integer toMinute) {
        SourceFile file = readyFile(fileId, FileKind.RECORDING);
        long from = fromMinute == null ? 0 : fromMinute * 60_000L;
        long to = toMinute == null ? Long.MAX_VALUE : toMinute * 60_000L;
        StringBuilder text = new StringBuilder();
        for (Segment segment : segments.findByFileIdOrderByStartMs(fileId)) {
            if (segment.getStartMs() < from || segment.getStartMs() >= to) {
                continue;
            }
            String line = "[%s] %s%n".formatted(clock(segment.getStartMs()), segment.getContent());
            if (!text.isEmpty() && text.length() + line.length() > MAX_SLICE_CHARS) {
                int next = (int) (segment.getStartMs() / 60_000);
                return new Slice(fileId, file.getName(), text.toString(), next,
                        "내용이 더 있습니다. fromMinute=" + next + " 로 이어서 요청하세요.");
            }
            text.append(line);
        }
        return new Slice(fileId, file.getName(), text.toString(), null,
                text.isEmpty() ? "이 범위에는 전사된 말이 없습니다." : null);
    }

    @Transactional(readOnly = true)
    public Slice material(Long fileId, Integer fromPage, Integer toPage) {
        SourceFile file = readyFile(fileId, FileKind.MATERIAL);
        int from = fromPage == null ? 1 : fromPage;
        int to = toPage == null ? Integer.MAX_VALUE : toPage;
        StringBuilder text = new StringBuilder();
        for (SourcePage page : pages.findByFileIdOrderByPageNo(fileId)) {
            if (page.getPageNo() < from || page.getPageNo() > to) {
                continue;
            }
            String block = "[%s]%n%s%n".formatted(location(file.getName(), page.getPageNo()), page.getContent());
            if (!text.isEmpty() && text.length() + block.length() > MAX_SLICE_CHARS) {
                return new Slice(fileId, file.getName(), text.toString(), page.getPageNo(),
                        "내용이 더 있습니다. fromPage=" + page.getPageNo() + " 로 이어서 요청하세요.");
            }
            text.append(block);
        }
        return new Slice(fileId, file.getName(), text.toString(), null,
                text.isEmpty() ? "이 범위에는 쪽이 없습니다." : null);
    }

    /** 범위와 한 주라도 겹치는 노트를 주차 순서로 돌려준다. 새 노트로 바뀐 옛 노트는 뺀다. */
    @Transactional(readOnly = true)
    public List<NoteView> notes(String courseName, Integer fromWeek, Integer toWeek) {
        return notes(courseName, fromWeek, toWeek, false);
    }

    @Transactional(readOnly = true)
    public List<NoteView> notes(String courseName, Integer fromWeek, Integer toWeek, boolean includeReplaced) {
        int from = fromWeek == null ? 0 : fromWeek;
        int to = toWeek == null ? MAX_WEEK : toWeek;
        return notes.findByCourseOrderById(course(courseName)).stream()
                .filter(note -> includeReplaced || note.getReplacedById() == null)
                .filter(note -> note.getWeeks().stream().anyMatch(week -> week >= from && week <= to))
                .sorted(Comparator.comparing((Note note) -> note.getWeeks().get(0)).thenComparing(Note::getId))
                .map(this::view)
                .toList();
    }

    /** 화면에서 문장을 눌러 재생할 때 쓰는 전체 구간. */
    @Transactional(readOnly = true)
    public List<SegmentView> segments(Long fileId) {
        readyFile(fileId, FileKind.RECORDING);
        return segments.findByFileIdOrderByStartMs(fileId).stream()
                .map(segment -> new SegmentView(segment.getStartMs(), segment.getEndMs(), segment.getContent()))
                .toList();
    }

    /** 화면에서 자료를 쪽 단위로 보여 줄 때 쓰는 전체 쪽. */
    @Transactional(readOnly = true)
    public List<PageView> pageList(Long fileId) {
        SourceFile file = readyFile(fileId, FileKind.MATERIAL);
        return pages.findByFileIdOrderByPageNo(fileId).stream()
                .map(page -> new PageView(page.getPageNo(), location(file.getName(), page.getPageNo()),
                        page.getContent()))
                .toList();
    }

    @Transactional(readOnly = true)
    public StoredFile storedFile(Long fileId) {
        return files.findById(fileId)
                .filter(file -> file.getPath() != null)
                .map(file -> new StoredFile(file.getName(), file.getPath()))
                .orElseThrow(() -> KoknoteException.notFound("저장된 파일이 없습니다: " + fileId));
    }

    /** 과목에서 검색할 파일. 주차 범위를 주면 그 범위와 과목 공통 자료만 고른다. */
    @Transactional(readOnly = true)
    public Scope scope(String courseName, Integer fromWeek, Integer toWeek) {
        int from = fromWeek == null ? Folder.COMMON_WEEK : fromWeek;
        int to = toWeek == null ? MAX_WEEK : toWeek;
        List<SearchableFile> ready = new ArrayList<>();
        int notReady = 0;
        for (Folder folder : folders.findByCourseOrderByWeek(course(courseName))) {
            int week = folder.getWeek();
            if (week != Folder.COMMON_WEEK && (week < from || week > to)) {
                continue;
            }
            for (SourceFile file : files.findByFolderOrderById(folder)) {
                if (file.getStatus() == FileStatus.DONE && file.isIndexed()) {
                    ready.add(new SearchableFile(file.getId(), file.getName(), file.getKind(), week));
                } else if (file.getStatus() != FileStatus.WAITING_UPLOAD) {
                    notReady++;
                }
            }
        }
        return new Scope(ready, notReady);
    }

    public NoteView saveNote(String courseName, List<Integer> weeks, String title, String content) {
        return saveNote(courseName, weeks, title, content, null);
    }

    /**
     * 항상 새 노트를 만든다. 기존 노트의 내용은 바꾸거나 지우지 않는다. replaces 로 지정한 같은 과목의 노트는
     * 새 노트로 바뀐 것으로 표시해, 틀린 옛 내용이 시험 정리에 섞이지 않게 한다.
     */
    public NoteView saveNote(String courseName, List<Integer> weeks, String title, String content,
                             List<Long> replaces) {
        if (weeks == null || weeks.isEmpty()) {
            throw KoknoteException.badRequest("노트의 주차를 하나 이상 지정하세요.");
        }
        weeks.forEach(this::checkWeek);
        if (title == null || title.isBlank() || title.length() > 200 || content == null || content.isBlank()) {
            throw KoknoteException.badRequest("제목(200자 이하)과 내용을 입력하세요.");
        }
        List<Integer> sorted = weeks.stream().distinct().sorted().toList();
        Course course = course(courseName);
        List<Note> old = replaces == null ? List.of() : replaces.stream().distinct()
                .map(id -> notes.findById(id)
                        .filter(note -> note.getCourse().getId().equals(course.getId()))
                        .orElseThrow(() -> KoknoteException.notFound("이 과목에 없는 노트 ID: " + id)))
                .toList();
        Note saved = notes.save(new Note(course, sorted, title.strip(), content));
        old.forEach(note -> note.replacedBy(saved.getId()));
        return view(saved);
    }

    /** 녹음에서 자동으로 만든 노트를 저장한다. */
    public void saveAutoNote(Long fileId, String courseName, int week, String title, String content) {
        NoteView saved = saveNote(courseName, List.of(week), title, content);
        notes.findById(saved.id()).orElseThrow().madeFrom(fileId);
    }

    private void checkWeek(Integer week) {
        if (week == null || week < Folder.COMMON_WEEK || week > MAX_WEEK) {
            throw KoknoteException.badRequest("주차는 0(과목 공통)부터 " + MAX_WEEK + " 사이여야 합니다.");
        }
    }

    private Course course(String name) {
        return courses.findByName(name == null ? "" : name.strip()).orElseThrow(() -> KoknoteException.notFound(
                "없는 과목입니다: " + name + ". 있는 과목: "
                        + courses.findAllByOrderByName().stream().map(Course::getName).toList()));
    }

    private SourceFile readyFile(Long fileId, FileKind kind) {
        SourceFile file = files.findById(fileId)
                .filter(found -> found.getKind() == kind)
                .orElseThrow(() -> KoknoteException.notFound(
                        (kind == FileKind.RECORDING ? "없는 녹음 ID" : "없는 자료 ID") + ": " + fileId));
        if (file.getStatus() != FileStatus.DONE) {
            throw KoknoteException.badRequest("아직 준비되지 않았습니다. 상태: " + file.getStatus()
                    + (file.getMessage() == null ? "" : " (" + file.getMessage() + ")"));
        }
        return file;
    }

    private FolderView view(Folder folder) {
        return new FolderView(folder.getId(), folder.getWeek(),
                files.findByFolderOrderById(folder).stream()
                        .map(this::view)
                        .toList());
    }

    private FileView view(SourceFile file) {
        boolean done = file.getStatus() == FileStatus.DONE;
        Long duration = done && file.getKind() == FileKind.RECORDING
                ? segments.findFirstByFileIdOrderByEndMsDesc(file.getId()).map(Segment::getEndMs).orElse(null)
                : null;
        String preview = done && file.getKind() == FileKind.MATERIAL
                ? pages.findFirstByFileIdOrderByPageNo(file.getId())
                        .map(page -> head(page.getContent()))
                        .orElse(null)
                : null;
        return new FileView(file.getId(), file.getName(), file.getKind(), file.getStatus(), file.getMessage(),
                file.getCreatedAt(), duration, preview);
    }

    private static String head(String text) {
        String trimmed = text.strip();
        return trimmed.length() <= PREVIEW_CHARS ? trimmed : trimmed.substring(0, PREVIEW_CHARS);
    }

    private NoteView view(Note note) {
        return new NoteView(note.getId(), note.getWeeks(), note.getTitle(), note.getContent(), note.getCreatedAt(),
                note.getReplacedById());
    }

    /** 검색 결과(AI 서버)와 같은 위치 표기: PDF 는 쪽, 노트북은 셀, 글 파일은 줄 범위. */
    static String location(String fileName, int number) {
        String extension = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case "ipynb" -> "셀 " + number;
            case "py", "txt", "md" -> "줄 " + ((number - 1) * LINES_PER_PAGE + 1) + "~" + number * LINES_PER_PAGE;
            default -> number + "쪽";
        };
    }

    static String clock(long millis) {
        long seconds = millis / 1000;
        return "%02d:%02d".formatted(seconds / 60, seconds % 60);
    }
}
