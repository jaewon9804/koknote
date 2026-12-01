package com.koknote.web;

import com.koknote.KoknoteException;
import com.koknote.library.LibraryService;
import com.koknote.library.Views.CourseView;
import com.koknote.library.Views.FolderView;
import com.koknote.library.Views.NoteView;
import com.koknote.library.Views.PageView;
import com.koknote.library.Views.SegmentView;
import com.koknote.library.Views.Slice;
import com.koknote.library.Views.StoredFile;
import com.koknote.processing.ProcessingService;
import com.koknote.processing.RemovalService;
import com.koknote.search.SearchService;
import com.koknote.upload.UploadService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class ApiController {

    private static final Map<String, String> CONTENT_TYPES = Map.of(
            "m4a", "audio/mp4", "mp3", "audio/mpeg", "wav", "audio/wav", "aac", "audio/aac",
            "flac", "audio/flac", "ogg", "audio/ogg", "pdf", "application/pdf");

    record FolderRequest(String course, int week) {
    }

    record UploadRequest(Long folderId, String fileName) {
    }

    record QuestionRequest(String course, String question, Integer fromWeek, Integer toWeek) {
    }

    record NoteRequest(String course, List<Integer> weeks, String title, String content, List<Long> replaces) {
    }

    private final LibraryService library;
    private final UploadService uploads;
    private final ProcessingService processing;
    private final SearchService search;
    private final RemovalService removal;

    ApiController(LibraryService library, UploadService uploads, ProcessingService processing,
                  SearchService search, RemovalService removal) {
        this.removal = removal;
        this.search = search;
        this.library = library;
        this.uploads = uploads;
        this.processing = processing;
    }

    @GetMapping("/lectures")
    List<CourseView> lectures(@RequestParam(required = false) String course) {
        return library.list(course);
    }

    @PostMapping("/folders")
    FolderView createFolder(@RequestBody FolderRequest request) {
        return library.createFolder(request.course(), request.week());
    }

    @PostMapping("/uploads")
    UploadService.Upload createUpload(@RequestBody UploadRequest request) {
        return uploads.create(request.folderId(), request.fileName());
    }

    @PutMapping("/uploads/{token}")
    Map<String, Object> receive(@PathVariable String token, HttpServletRequest request) throws IOException {
        Long fileId = uploads.receive(token, request.getInputStream());
        return Map.of("fileId", fileId, "status", "UPLOADED");
    }

    @GetMapping("/files/{id}/transcript")
    Slice transcript(@PathVariable Long id, @RequestParam(required = false) Integer fromMinute,
                     @RequestParam(required = false) Integer toMinute) {
        return library.transcript(id, fromMinute, toMinute);
    }

    @GetMapping("/files/{id}/segments")
    List<SegmentView> segments(@PathVariable Long id) {
        return library.segments(id);
    }

    /** 원본 파일. Range 요청을 Spring 이 처리해 녹음의 원하는 시각부터 재생할 수 있다. */
    @GetMapping("/files/{id}/content")
    ResponseEntity<Resource> content(@PathVariable Long id) {
        StoredFile file = library.storedFile(id);
        FileSystemResource resource = new FileSystemResource(file.path());
        if (!resource.exists()) {
            throw KoknoteException.notFound("파일이 없습니다: " + id);
        }
        String extension = file.path().substring(file.path().lastIndexOf('.') + 1);
        MediaType type = MediaType.parseMediaType(CONTENT_TYPES.getOrDefault(extension, "text/plain;charset=UTF-8"));
        return ResponseEntity.ok().contentType(type).header("X-Content-Type-Options", "nosniff").body(resource);
    }

    @GetMapping("/files/{id}/pages")
    Slice pages(@PathVariable Long id, @RequestParam(required = false) Integer fromPage,
                @RequestParam(required = false) Integer toPage) {
        return library.material(id, fromPage, toPage);
    }

    @GetMapping("/files/{id}/page-list")
    List<PageView> pageList(@PathVariable Long id) {
        return library.pageList(id);
    }

    @PostMapping("/files/{id}/retry")
    void retry(@PathVariable Long id) {
        processing.retry(id);
    }

    @DeleteMapping("/files/{id}")
    void delete(@PathVariable Long id) {
        removal.delete(id);
    }

    @GetMapping("/search")
    SearchService.Found search(@RequestParam String course, @RequestParam String q,
                               @RequestParam(required = false) Integer fromWeek,
                               @RequestParam(required = false) Integer toWeek) {
        return search.search(course, q, fromWeek, toWeek);
    }

    @PostMapping("/questions")
    SearchService.Reply ask(@RequestBody QuestionRequest request) {
        return search.ask(request.course(), request.question(), request.fromWeek(), request.toWeek());
    }

    @GetMapping("/notes")
    List<NoteView> notes(@RequestParam String course, @RequestParam(required = false) Integer fromWeek,
                         @RequestParam(required = false) Integer toWeek,
                         @RequestParam(defaultValue = "false") boolean includeReplaced) {
        return library.notes(course, fromWeek, toWeek, includeReplaced);
    }

    @PostMapping("/notes")
    NoteView saveNote(@RequestBody NoteRequest request) {
        return library.saveNote(request.course(), request.weeks(), request.title(), request.content(),
                request.replaces());
    }
}
