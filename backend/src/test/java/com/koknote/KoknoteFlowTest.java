package com.koknote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.koknote.library.FileStatus;
import com.koknote.library.LibraryService;
import com.koknote.library.Views.FolderView;
import com.koknote.processing.AiClient;
import com.koknote.processing.AiFailedException;
import com.koknote.processing.ProcessingService;
import com.koknote.upload.UploadService;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class KoknoteFlowTest {

    @Autowired
    LibraryService library;
    @Autowired
    UploadService uploads;
    @Autowired
    MockMvc http;
    @Autowired
    ProcessingService processing;
    @Autowired
    com.koknote.processing.RemovalService removal;
    @Autowired
    com.koknote.search.SearchService search;
    @MockitoBean
    AiClient ai;

    private static InputStream mp3() {
        return new ByteArrayInputStream("ID3 audio".getBytes(StandardCharsets.US_ASCII));
    }

    private static InputStream pdf() {
        return new ByteArrayInputStream("%PDF-1.4 doc".getBytes(StandardCharsets.US_ASCII));
    }

    private static String token(UploadService.Upload upload) {
        return upload.uploadUrl().substring(upload.uploadUrl().lastIndexOf('/') + 1);
    }

    private FileStatus statusOf(Long fileId) {
        return library.list(null).stream()
                .flatMap(course -> course.folders().stream())
                .flatMap(folder -> folder.files().stream())
                .filter(file -> file.id().equals(fileId))
                .findFirst().orElseThrow().status();
    }

    @Test
    void sameFolderIsReused() {
        assertThat(library.createFolder("자료구조", 6).folderId())
                .isEqualTo(library.createFolder(" 자료구조 ", 6).folderId());
        assertThatThrownBy(() -> library.createFolder("자료구조", 31)).isInstanceOf(KoknoteException.class);
    }

    @Test
    void recordingWaitsForMaterialAndUsesItsTerms() {
        FolderView folder = library.createFolder("자료구조", 6);
        var recording = uploads.create(folder.folderId(), "수업.mp3");
        var material = uploads.create(folder.folderId(), "슬라이드.pdf");
        when(ai.parse(any())).thenReturn(List.of(new AiClient.ParsedPage(1, "스택")));
        when(ai.selectTerms(anyList(), anyList())).thenReturn(List.of("스택"));
        when(ai.transcribe(any(), anyList())).thenReturn(List.of(
                new AiClient.TranscribedSegment(1000, 2000, "오늘은 스택"),
                new AiClient.TranscribedSegment(61_000, 62_000, "다음")));

        uploads.receive(token(recording), mp3());
        assertThat(processing.runNext()).as("자료가 도착하기 전에는 전사하지 않는다").isFalse();

        uploads.receive(token(material), pdf());
        assertThat(processing.runNext()).isTrue();
        assertThat(processing.runNext()).isTrue();

        verify(ai).transcribe(any(), org.mockito.ArgumentMatchers.eq(List.of("스택")));
        assertThat(statusOf(recording.fileId())).isEqualTo(FileStatus.DONE);
        assertThat(library.transcript(recording.fileId(), null, null).text())
                .contains("[00:01] 오늘은 스택", "[01:01] 다음");
        assertThat(library.transcript(recording.fileId(), 1, null).text()).doesNotContain("스택");
        assertThat(library.material(material.fileId(), null, null).text()).contains("[1쪽]", "스택");
    }

    @Test
    void recordingWithoutMaterialIsTranscribedWithoutTerms() {
        var recording = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList())).thenReturn(List.of());
        uploads.receive(token(recording), mp3());
        processing.runNext();
        verify(ai).transcribe(any(), org.mockito.ArgumentMatchers.eq(List.of()));
    }

    @Test
    void longTranscriptIsSliced() {
        var recording = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList())).thenReturn(java.util.stream.IntStream.range(0, 200)
                .mapToObj(i -> new AiClient.TranscribedSegment(i * 30_000L, i * 30_000L + 1, "가".repeat(100)))
                .toList());
        uploads.receive(token(recording), mp3());
        processing.runNext();

        var first = library.transcript(recording.fileId(), null, null);
        assertThat(first.text().length()).isLessThanOrEqualTo(12_000);
        assertThat(first.next()).isNotNull();
        assertThat(library.transcript(recording.fileId(), first.next(), null).text()).isNotEmpty();
    }

    @Test
    void uploadAddressWorksOnlyOnce() {
        var upload = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.pdf");
        uploads.receive(token(upload), pdf());
        assertThatThrownBy(() -> uploads.receive(token(upload), pdf())).hasMessageContaining("이미 사용한");
    }

    @Test
    void wrongContentIsRejectedAndAddressStaysUsable() {
        var upload = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.pdf");
        assertThatThrownBy(() -> uploads.receive(token(upload), mp3())).hasMessageContaining("형식이 아닙니다");
        uploads.receive(token(upload), pdf());
        assertThat(statusOf(upload.fileId())).isEqualTo(FileStatus.UPLOADED);
    }

    @Test
    void unsupportedFileAndDailyLimitAreRejected() {
        Long folderId = library.createFolder("자료구조", 1).folderId();
        assertThatThrownBy(() -> uploads.create(folderId, "a.zip")).hasMessageContaining("지원하지 않는");
        for (int i = 0; i < 3; i++) {
            uploads.receive(token(uploads.create(folderId, i + ".mp3")), mp3());
        }
        assertThatThrownBy(() -> uploads.create(folderId, "4.mp3")).hasMessageContaining("하루에");
    }

    @Test
    void failedFileCanBeRetried() {
        var upload = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.pdf");
        when(ai.parse(any())).thenThrow(new AiFailedException("변환 실패"))
                .thenReturn(List.of(new AiClient.ParsedPage(1, "본문")));
        uploads.receive(token(upload), pdf());
        processing.runNext();
        assertThat(statusOf(upload.fileId())).isEqualTo(FileStatus.FAILED);
        assertThatThrownBy(() -> library.material(upload.fileId(), null, null)).hasMessageContaining("변환 실패");

        processing.retry(upload.fileId());
        processing.runNext();
        assertThat(statusOf(upload.fileId())).isEqualTo(FileStatus.DONE);
    }

    @Test
    void finishedFilesAreIndexedAndSearchStaysInsideWeekRange() {
        var week2 = uploads.create(library.createFolder("자료구조", 2).folderId(), "a.pdf");
        var week7 = uploads.create(library.createFolder("자료구조", 7).folderId(), "b.pdf");
        var common = uploads.create(library.createFolder("자료구조", 0).folderId(), "c.pdf");
        when(ai.parse(any())).thenReturn(List.of(new AiClient.ParsedPage(1, "본문")));
        for (var upload : List.of(week2, week7, common)) {
            uploads.receive(token(upload), pdf());
        }
        while (processing.runNext()) {
            // 처리와 색인을 모두 끝낸다.
        }
        verify(ai).index(org.mockito.ArgumentMatchers.eq(week2.fileId()), org.mockito.ArgumentMatchers.eq(
                new AiClient.IndexRequest("material", "pdf", "자료구조 2주차 · a.pdf",
                        List.of(new AiClient.IndexUnit(1, 1, "본문")))));
        when(ai.search(any(), anyList(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(
                new AiClient.Hit(week2.fileId(), "1쪽", 1, "본문"),
                new AiClient.Hit(week7.fileId(), "1쪽", 1, "범위 밖")));

        var found = search.search("자료구조", "질문", 1, 3);

        var asked = org.mockito.ArgumentCaptor.<List<Long>>captor();
        verify(ai).search(any(), asked.capture(), org.mockito.ArgumentMatchers.anyInt());
        assertThat(asked.getValue()).containsExactlyInAnyOrder(week2.fileId(), common.fileId());
        assertThat(found.passages()).extracting("fileName").containsExactly("a.pdf");
        assertThat(found.hint()).isNull();
    }

    @Test
    void indexFailureKeepsFileDoneAndStopsAfterThreeAttempts() {
        var upload = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.pdf");
        when(ai.parse(any())).thenReturn(List.of(new AiClient.ParsedPage(1, "본문")));
        org.mockito.Mockito.doThrow(new AiFailedException("임베딩 실패")).when(ai)
                .index(org.mockito.ArgumentMatchers.anyLong(), any());
        uploads.receive(token(upload), pdf());
        for (int i = 0; i < 6; i++) {
            processing.runNext();
        }
        verify(ai, org.mockito.Mockito.times(3)).index(org.mockito.ArgumentMatchers.anyLong(), any());
        assertThat(statusOf(upload.fileId())).isEqualTo(FileStatus.DONE);
        assertThat(search.ask("자료구조", "질문", null, null).hint()).contains("1개");
    }

    @Test
    void recordingCanBeReadAsSegmentsAndStreamedByRange() throws Exception {
        var recording = uploads.create(library.createFolder("자료구조", 1).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList()))
                .thenReturn(List.of(new AiClient.TranscribedSegment(1000, 2000, "첫 문장")));
        uploads.receive(token(recording), mp3());
        processing.runNext();

        http.perform(get("/api/files/{id}/segments", recording.fileId()).header("Host", "localhost"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].startMs").value(1000));
        http.perform(get("/api/files/{id}/content", recording.fileId())
                        .header("Host", "localhost").header("Range", "bytes=0-2"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Type", "audio/mpeg"))
                .andExpect(content().string("ID3"));
        http.perform(get("/api/files/{id}/content", 999).header("Host", "localhost"))
                .andExpect(status().isNotFound());
    }

    @Test
    void finishedRecordingGetsOneNote() {
        var recording = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList()))
                .thenReturn(List.of(new AiClient.TranscribedSegment(0, 1000, "스택")));
        when(ai.writeNote(anyList())).thenReturn("## 다룬 내용");
        uploads.receive(token(recording), mp3());
        for (int i = 0; i < 6; i++) {
            processing.runNext();
        }
        assertThat(library.notes("자료구조", 6, 6)).extracting("title", "content")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("a.mp3 자동 정리", "## 다룬 내용"));
    }

    @Test
    void noteFailureStopsAfterThreeAttemptsAndKeepsRecording() {
        var recording = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList()))
                .thenReturn(List.of(new AiClient.TranscribedSegment(0, 1000, "스택")));
        when(ai.writeNote(anyList())).thenThrow(new AiFailedException("Solar 실패"));
        uploads.receive(token(recording), mp3());
        for (int i = 0; i < 8; i++) {
            processing.runNext();
        }
        verify(ai, org.mockito.Mockito.times(3)).writeNote(anyList());
        assertThat(statusOf(recording.fileId())).isEqualTo(FileStatus.DONE);
        assertThat(library.notes("자료구조", null, null)).isEmpty();
    }

    @Test
    void replacedNotesAreHiddenButKept() {
        library.createFolder("자료구조", 4);
        library.createFolder("데이터분석", 1);
        var wrong = library.saveNote("자료구조", List.of(4), "처음", "틀린 내용");
        var other = library.saveNote("데이터분석", List.of(1), "다른 과목", "내용");
        assertThatThrownBy(() -> library.saveNote("자료구조", List.of(4), "x", "y", List.of(other.id())))
                .hasMessageContaining("없는 노트 ID");

        var fixed = library.saveNote("자료구조", List.of(4), "수정", "맞는 내용", List.of(wrong.id()));

        assertThat(library.notes("자료구조", 4, 4)).extracting("title").containsExactly("수정");
        assertThat(library.notes("자료구조", 4, 4, true)).extracting("title", "content", "replacedById")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("처음", "틀린 내용", fixed.id()),
                        org.assertj.core.groups.Tuple.tuple("수정", "맞는 내용", null));
        assertThat(library.notes("데이터분석", null, null)).hasSize(1);
    }

    @Test
    void materialLocationsFollowTheFileType() {
        var notebook = uploads.create(library.createFolder("자료구조", 3).folderId(), "실습.ipynb");
        when(ai.parse(any())).thenReturn(List.of(new AiClient.ParsedPage(2, "code")));
        uploads.receive(token(notebook), new ByteArrayInputStream("{}".getBytes(StandardCharsets.US_ASCII)));
        processing.runNext();
        assertThat(library.material(notebook.fileId(), null, null).text()).startsWith("[셀 2]");
    }

    @Test
    void listShowsLengthAndPreviewAndPagesCanBeRead() throws Exception {
        var folder = library.createFolder("자료구조", 6);
        var recording = uploads.create(folder.folderId(), "a.mp3");
        var material = uploads.create(folder.folderId(), "자료.pdf");
        assertThat(recording.pageUrl()).endsWith("/#/upload/" + token(recording));
        when(ai.transcribe(any(), anyList()))
                .thenReturn(List.of(new AiClient.TranscribedSegment(0, 1000, "첫"),
                        new AiClient.TranscribedSegment(1000, 4200, "끝")));
        when(ai.parse(any())).thenReturn(List.of(new AiClient.ParsedPage(1, "6장 스택 " + "가".repeat(300))));
        uploads.receive(token(recording), mp3());
        uploads.receive(token(material), pdf());
        for (int i = 0; i < 6; i++) {
            processing.runNext();
        }

        var files = library.list("자료구조").get(0).folders().get(0).files();
        assertThat(files).extracting("durationMs").containsExactly(4200L, null);
        assertThat(files.get(1).preview()).startsWith("6장 스택").hasSize(120);
        assertThat(files).allSatisfy(file -> assertThat(file.createdAt()).isNotNull());
        http.perform(get("/api/files/{id}/page-list", material.fileId()).header("Host", "localhost"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].location").value("1쪽"));
    }

    @Test
    void answerKeepsCoverage() {
        var recording = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList()))
                .thenReturn(List.of(new AiClient.TranscribedSegment(0, 1000, "스택")));
        uploads.receive(token(recording), mp3());
        for (int i = 0; i < 6; i++) {
            processing.runNext();
        }
        when(ai.answer(any(), anyList()))
                .thenReturn(new AiClient.Answer(true, "partial", "일부", List.of()));

        assertThat(search.ask("자료구조", "질문", null, null).coverage()).isEqualTo("partial");
    }

    private UploadService.Upload processedRecording() {
        var recording = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.mp3");
        when(ai.transcribe(any(), anyList()))
                .thenReturn(List.of(new AiClient.TranscribedSegment(0, 1000, "스택")));
        when(ai.writeNote(anyList())).thenReturn("## 다룬 내용");
        uploads.receive(token(recording), mp3());
        return recording;
    }

    private void processAll() {
        for (int i = 0; i < 6; i++) {
            processing.runNext();
        }
    }

    private int fileCount() {
        return library.list("자료구조").get(0).folders().get(0).files().size();
    }

    @Test
    void deleteRemovesFileAndWhatWasMadeFromItButKeepsWrittenNotes() throws Exception {
        var recording = processedRecording();
        var other = uploads.create(library.createFolder("자료구조", 6).folderId(), "b.mp3");
        uploads.receive(token(other), mp3());
        for (int i = 0; i < 8; i++) {
            processing.runNext();
        }
        library.saveNote("자료구조", List.of(6), "직접 쓴 노트", "내용");
        var stored = java.nio.file.Path.of(library.storedFile(recording.fileId()).path());
        assertThat(stored).exists();

        http.perform(delete("/api/files/{id}", recording.fileId())
                        .header("Host", "localhost").header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk());

        verify(ai).removeIndex(recording.fileId());
        assertThat(stored).doesNotExist();
        assertThat(fileCount()).isEqualTo(1);
        assertThatThrownBy(() -> library.segments(recording.fileId())).hasMessageContaining("없는 녹음 ID");
        assertThat(library.segments(other.fileId())).hasSize(1);
        assertThat(library.notes("자료구조", null, null, true)).extracting("title")
                .containsExactlyInAnyOrder("b.mp3 자동 정리", "직접 쓴 노트");
        http.perform(delete("/api/files/{id}", recording.fileId()).header("Host", "localhost"))
                .andExpect(status().isNotFound());
    }

    @Test
    void nothingIsDeletedWhenTheIndexCannotBeRemoved() {
        var recording = processedRecording();
        processAll();
        org.mockito.Mockito.doThrow(new AiFailedException("AI 서버에 연결하지 못했습니다."))
                .when(ai).removeIndex(recording.fileId());

        assertThatThrownBy(() -> removal.delete(recording.fileId())).hasMessageContaining("삭제하지 않았습니다");

        assertThat(fileCount()).isEqualTo(1);
        assertThat(java.nio.file.Path.of(library.storedFile(recording.fileId()).path())).exists();
        assertThat(library.segments(recording.fileId())).hasSize(1);
        assertThat(library.notes("자료구조", null, null)).hasSize(1);
    }

    @Test
    void fileBeingProcessedCannotBeDeleted() {
        var material = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.pdf");
        when(ai.parse(any())).thenAnswer(call -> {
            assertThatThrownBy(() -> removal.delete(material.fileId())).hasMessageContaining("처리 중");
            return List.of(new AiClient.ParsedPage(1, "본문"));
        });
        uploads.receive(token(material), pdf());
        processing.runNext();
        assertThat(statusOf(material.fileId())).isEqualTo(FileStatus.DONE);
    }

    @Test
    void deletedPendingUploadStopsAcceptingFiles() {
        var upload = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.pdf");
        removal.delete(upload.fileId());
        assertThatThrownBy(() -> uploads.receive(token(upload), pdf())).hasMessageContaining("만료됐거나");
        assertThat(fileCount()).isZero();
    }

    @Test
    void indexMadeForADeletedFileIsRemovedAgain() {
        var material = uploads.create(library.createFolder("자료구조", 6).folderId(), "a.pdf");
        when(ai.parse(any())).thenReturn(List.of(new AiClient.ParsedPage(1, "본문")));
        org.mockito.Mockito.doAnswer(call -> {
            removal.delete(material.fileId());
            return null;
        }).when(ai).index(org.mockito.ArgumentMatchers.anyLong(), any());
        uploads.receive(token(material), pdf());
        processAll();
        verify(ai, org.mockito.Mockito.times(2)).removeIndex(material.fileId());
        assertThat(fileCount()).isZero();
    }

    @Test
    void noteIsNotSavedForARecordingDeletedWhileWritingIt() {
        var recording = processedRecording();
        when(ai.writeNote(anyList())).thenAnswer(call -> {
            removal.delete(recording.fileId());
            return "## 다룬 내용";
        });
        processAll();
        assertThat(fileCount()).isZero();
        assertThat(library.notes("자료구조", null, null, true)).isEmpty();
    }

    @Test
    void notesAreCollectedByWeekRange() {
        library.createFolder("자료구조", 2);
        library.saveNote("자료구조", List.of(3), "3주차", "내용");
        library.saveNote("자료구조", List.of(2), "2주차", "내용");
        library.saveNote("자료구조", List.of(7), "7주차", "내용");
        assertThat(library.notes("자료구조", 2, 6)).extracting("title").containsExactly("2주차", "3주차");
        assertThatThrownBy(() -> library.notes("없음", null, null)).hasMessageContaining("있는 과목");
    }
}
