package com.koknote.mcp;

import com.koknote.library.LibraryService;
import com.koknote.library.Views.CourseView;
import com.koknote.library.Views.FolderView;
import com.koknote.library.Views.NoteView;
import com.koknote.library.Views.Slice;
import com.koknote.search.SearchService;
import com.koknote.upload.UploadService;
import java.util.List;
import org.springaicommunity.mcp.annotation.McpTool;
import org.springaicommunity.mcp.annotation.McpTool.McpAnnotations;
import org.springaicommunity.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 외부 AI 에 여는 기능. 삭제·전사 재실행처럼 되돌리기 어렵거나 비용이 드는 기능은 열지 않는다. */
@Component
public class KoknoteTools {

    private final LibraryService library;
    private final UploadService uploads;

    private final SearchService search;

    public KoknoteTools(LibraryService library, UploadService uploads, SearchService search) {
        this.search = search;
        this.library = library;
        this.uploads = uploads;
    }

    @McpTool(name = "list_lectures",
            description = "과목, 주차 폴더, 파일(녹음 RECORDING, 자료 MATERIAL)의 ID 와 처리 상태를 돌려준다. "
                    + "다른 도구에 넣을 ID 는 여기서 확인한다. 파일 상태가 DONE 이어야 내용을 가져올 수 있다.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false))
    public List<CourseView> listLectures(
            @McpToolParam(required = false, description = "과목 이름. 비우면 전체") String course) {
        return library.list(course);
    }

    @McpTool(name = "create_folder",
            description = "과목의 주차 폴더를 만든다. 이미 있으면 기존 폴더를 돌려준다. "
                    + "사용자가 주차를 말하지 않았으면 추측하지 말고 묻는다.",
            annotations = @McpAnnotations(destructiveHint = false, idempotentHint = true))
    public FolderView createFolder(
            @McpToolParam(description = "과목 이름. 예: 자료구조") String course,
            @McpToolParam(description = "주차 1~30. 여러 주차에 함께 쓰는 과목 공통 자료는 0") int week) {
        return library.createFolder(course, week);
    }

    @McpTool(name = "create_upload",
            description = "파일 하나를 올릴 일회용 업로드 주소를 만든다. 파일 내용은 이 도구에 넣지 말고, "
                    + "돌려받은 command 의 파일 경로를 채워 셸에서 실행해 보낸다. 셸을 쓸 수 없으면 사용자에게 pageUrl 을 알려 준다. "
                    + "녹음과 자료를 함께 올릴 때는 모든 파일의 주소를 먼저 만든 뒤 보낸다. 그래야 자료의 용어가 전사에 반영된다. "
                    + "녹음은 m4a, mp3, wav, aac, flac, ogg, 자료는 pdf, ipynb, py, txt, md.",
            annotations = @McpAnnotations(destructiveHint = false))
    public UploadService.Upload createUpload(
            @McpToolParam(description = "create_folder 나 list_lectures 로 얻은 폴더 ID") long folderId,
            @McpToolParam(description = "확장자를 포함한 파일 이름") String fileName) {
        return uploads.create(folderId, fileName);
    }

    @McpTool(name = "get_transcript",
            description = "녹음의 전사를 [분:초] 시각과 함께 돌려준다. 길면 일부만 오며 next 값을 fromMinute 로 넣어 이어 받는다. "
                    + "전사에는 오인식이 있을 수 있다.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false))
    public Slice getTranscript(
            @McpToolParam(description = "녹음 파일 ID") long recordingId,
            @McpToolParam(required = false, description = "시작 분(포함)") Integer fromMinute,
            @McpToolParam(required = false, description = "끝 분(제외)") Integer toMinute) {
        return library.transcript(recordingId, fromMinute, toMinute);
    }

    @McpTool(name = "get_material",
            description = "수업 자료의 내용을 위치(PDF 는 쪽, 노트북은 셀, 글 파일은 줄 범위)와 함께 돌려준다. "
                    + "길면 일부만 오며 next 값을 fromPage 로 넣어 이어 받는다.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false))
    public Slice getMaterial(
            @McpToolParam(description = "자료 파일 ID") long materialId,
            @McpToolParam(required = false, description = "시작 쪽(포함)") Integer fromPage,
            @McpToolParam(required = false, description = "끝 쪽(포함)") Integer toPage) {
        return library.material(materialId, fromPage, toPage);
    }

    @McpTool(name = "search_course",
            description = "과목의 녹음 전사와 자료에서 질문과 뜻이 가까운 부분을 찾아 파일 이름, 녹음 시각, 쪽 번호와 함께 돌려준다. "
                    + "어느 주차에서 다뤘는지 모를 때 먼저 쓴다. 답에는 돌려받은 출처를 적고, "
                    + "결과가 질문과 관련 없으면 자료에서 찾지 못했다고 말한다.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false))
    public SearchService.Found searchCourse(
            @McpToolParam(description = "과목 이름") String course,
            @McpToolParam(description = "찾을 내용. 문장으로 적어도 된다") String query,
            @McpToolParam(required = false, description = "시작 주차(포함)") Integer fromWeek,
            @McpToolParam(required = false, description = "끝 주차(포함)") Integer toWeek) {
        return search.search(course, query, fromWeek, toWeek);
    }

    @McpTool(name = "get_notes",
            description = "저장해 둔 정리 노트를 주차 순서로 돌려준다(새 노트로 바뀐 옛 노트는 제외). 시험 대비 총정리는 먼저 이 노트를 모으고, "
                    + "세부 내용이 필요하면 get_transcript 와 get_material 로 원문을 확인한다.",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false))
    public List<NoteView> getNotes(
            @McpToolParam(description = "과목 이름") String course,
            @McpToolParam(required = false, description = "시작 주차(포함)") Integer fromWeek,
            @McpToolParam(required = false, description = "끝 주차(포함)") Integer toWeek) {
        return library.notes(course, fromWeek, toWeek);
    }

    @McpTool(name = "save_note",
            description = "정리 노트를 새로 저장한다. 내용에는 근거가 된 녹음 시각과 자료 위치(쪽, 셀)를 함께 적는다. "
                    + "기존 노트를 고치거나 다시 정리한 것이면 replacesNoteIds 에 옛 노트 ID(get_notes 로 확인)를 넣는다. "
                    + "옛 노트는 지워지지 않고 조회에서만 빠진다. 사용자가 원하지 않으면 넣지 않는다.",
            annotations = @McpAnnotations(destructiveHint = false))
    public NoteView saveNote(
            @McpToolParam(description = "과목 이름") String course,
            @McpToolParam(description = "노트가 다루는 주차 목록. 총정리는 여러 개") List<Integer> weeks,
            @McpToolParam(description = "제목") String title,
            @McpToolParam(description = "마크다운 본문") String content,
            @McpToolParam(required = false, description = "이 노트가 대신하는 같은 과목의 옛 노트 ID") List<Long> replacesNoteIds) {
        return library.saveNote(course, weeks, title, content, replacesNoteIds);
    }
}
