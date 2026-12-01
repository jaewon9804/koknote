package com.koknote.processing;

import java.nio.file.Path;
import java.util.List;

/** AI 서버(FastAPI) 호출. 계산만 맡기고 결과는 여기서 저장한다. */
public interface AiClient {

    record TranscribedSegment(long startMs, long endMs, String text) {
    }

    record ParsedPage(int number, String text) {
    }

    /** 녹음은 start·end 가 시각(ms), 자료는 쪽 번호다. */
    record IndexUnit(long start, long end, String text) {
    }

    record IndexRequest(String kind, String suffix, String title, List<IndexUnit> units) {
    }

    record Hit(long fileId, String location, long start, String text) {
    }

    record CitedHit(int number, long fileId, String location, long start, String text) {
    }

    /** coverage 는 full, partial, none 중 하나다. */
    record Answer(boolean answerable, String coverage, String answer, List<CitedHit> sources) {
    }

    /** 녹음 구간으로 만든 마크다운 정리. 정리할 내용이 없으면 빈 글자. */
    String writeNote(List<IndexUnit> segments);

    void index(long fileId, IndexRequest request);

    /** 검색 색인에서 이 파일의 조각을 지운다. 색인에 없어도 성공이다. */
    void removeIndex(long fileId);

    List<Hit> search(String query, List<Long> fileIds, int limit);

    Answer answer(String question, List<Long> fileIds);

    List<TranscribedSegment> transcribe(Path audio, List<String> keywords);

    List<ParsedPage> parse(Path document);

    List<String> selectTerms(List<String> documents, List<String> background);
}
