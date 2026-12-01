package com.koknote.library;

import java.time.Instant;
import java.util.List;

/** 화면과 MCP 에 돌려주는 모양. */
public final class Views {

    private Views() {
    }

    public record CourseView(String course, List<FolderView> folders) {
    }

    public record FolderView(Long folderId, int week, List<FileView> files) {
    }

    /** durationMs(마지막 말이 끝난 시각이며 파일 길이가 아니다)는 전사가 끝난 녹음, preview(첫 쪽의 앞부분)는 변환이 끝난 자료에만 있다. */
    public record FileView(Long id, String name, FileKind kind, FileStatus status, String message, Instant createdAt,
                           Long durationMs, String preview) {
    }

    /** 긴 내용은 잘라서 돌려주고 이어 받을 위치(next)를 알려 준다. next 가 없으면 끝이다. */
    public record Slice(Long fileId, String name, String text, Integer next, String hint) {
    }

    public record SegmentView(long startMs, long endMs, String text) {
    }

    /** 자료의 한 쪽(노트북은 셀, 글 파일은 줄 묶음). location 은 검색 결과의 위치 표기와 같다. */
    public record PageView(int number, String location, String text) {
    }

    /** 저장된 원본 파일의 위치. 경로는 서버가 정한 것만 쓴다. */
    public record StoredFile(String name, String path) {
    }

    public record SearchableFile(Long id, String name, FileKind kind, int week) {
    }

    /** 검색할 수 있는 파일과, 아직 검색에 들어가지 않은 파일 수. */
    public record Scope(List<SearchableFile> files, int notReady) {
    }

    /** replacedById 가 있으면 새 노트로 바뀐 옛 노트다. */
    public record NoteView(Long id, List<Integer> weeks, String title, String content, Instant createdAt,
                           Long replacedById) {
    }
}
