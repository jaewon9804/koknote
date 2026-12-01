package com.koknote.search;

import com.koknote.KoknoteException;
import com.koknote.library.FileKind;
import com.koknote.library.LibraryService;
import com.koknote.library.Views.Scope;
import com.koknote.library.Views.SearchableFile;
import com.koknote.processing.AiClient;
import com.koknote.processing.AiFailedException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 과목 안에서 찾고 답한다. 어떤 파일을 볼 수 있는지는 여기서 정하고 AI 서버에는 그 ID 만 넘긴다. */
@Service
public class SearchService {

    private static final int LIMIT = 6;
    private static final int MAX_QUERY = 500;

    /** startMs 는 녹음일 때만 있다. 화면에서 그 시각부터 들을 때 쓴다. */
    public record Passage(Integer number, long fileId, String fileName, FileKind kind, int week, String location,
                          Long startMs, String text) {
    }

    public record Found(List<Passage> passages, String hint) {
    }

    /** coverage 가 partial 이면 묻는 것의 일부만 근거에 있었다. */
    public record Reply(boolean answerable, String coverage, String answer, List<Passage> sources, String hint) {
    }

    private final LibraryService library;
    private final AiClient ai;

    public SearchService(LibraryService library, AiClient ai) {
        this.library = library;
        this.ai = ai;
    }

    public Found search(String course, String query, Integer fromWeek, Integer toWeek) {
        check(query);
        Scope scope = library.scope(course, fromWeek, toWeek);
        if (scope.files().isEmpty()) {
            return new Found(List.of(), hint(scope));
        }
        Map<Long, SearchableFile> allowed = byId(scope);
        List<Passage> passages = call(() -> ai.search(query, List.copyOf(allowed.keySet()), LIMIT)).stream()
                .filter(hit -> allowed.containsKey(hit.fileId()))
                .map(hit -> passage(null, allowed.get(hit.fileId()), hit.location(), hit.start(), hit.text()))
                .toList();
        return new Found(passages, hint(scope));
    }

    public Reply ask(String course, String question, Integer fromWeek, Integer toWeek) {
        check(question);
        Scope scope = library.scope(course, fromWeek, toWeek);
        if (scope.files().isEmpty()) {
            return new Reply(false, "none", "검색할 수 있는 녹음이나 자료가 없습니다.", List.of(), hint(scope));
        }
        Map<Long, SearchableFile> allowed = byId(scope);
        AiClient.Answer answer = call(() -> ai.answer(question, List.copyOf(allowed.keySet())));
        List<Passage> sources = answer.sources().stream()
                .filter(s -> allowed.containsKey(s.fileId()))
                .map(s -> passage(s.number(), allowed.get(s.fileId()), s.location(), s.start(), s.text()))
                .toList();
        return new Reply(answer.answerable(), answer.coverage(), answer.answer(), sources, hint(scope));
    }

    private static void check(String query) {
        if (query == null || query.isBlank() || query.length() > MAX_QUERY) {
            throw KoknoteException.badRequest("질문은 1~" + MAX_QUERY + "자로 입력하세요.");
        }
    }

    private static Map<Long, SearchableFile> byId(Scope scope) {
        return scope.files().stream().collect(Collectors.toMap(SearchableFile::id, Function.identity()));
    }

    private static Passage passage(Integer number, SearchableFile file, String location, long start, String text) {
        return new Passage(number, file.id(), file.name(), file.kind(), file.week(), location,
                file.kind() == FileKind.RECORDING ? start : null, text);
    }

    private static String hint(Scope scope) {
        if (scope.notReady() > 0) {
            return "아직 검색에 들어가지 않은 파일이 " + scope.notReady() + "개 있습니다(처리 중이거나 실패).";
        }
        return scope.files().isEmpty() ? "검색할 수 있는 파일이 없습니다." : null;
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (AiFailedException error) {
            throw new KoknoteException(HttpStatus.BAD_GATEWAY, error.getMessage());
        }
    }
}
