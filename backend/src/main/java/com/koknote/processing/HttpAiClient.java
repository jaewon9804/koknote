package com.koknote.processing;

import com.koknote.KoknoteProperties;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
class HttpAiClient implements AiClient {

    private record Transcription(List<TranscribedSegment> segments) {
    }

    private record Document(List<ParsedPage> pages) {
    }

    private record Terms(List<String> terms) {
    }

    private record Hits(List<Hit> hits) {
    }

    private record Indexed(int chunks) {
    }

    private record Written(String markdown) {
    }

    private record Failure(String message) {
    }

    private final RestClient client;

    HttpAiClient(RestClient.Builder builder, KoknoteProperties properties) {
        // uvicorn 은 HTTP/2 업그레이드를 받지 않으므로 1.1 로 고정한다.
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        // 긴 녹음의 전사를 기다린다.
        factory.setReadTimeout(Duration.ofMinutes(35));
        this.client = builder.baseUrl(properties.aiUrl()).requestFactory(factory).build();
    }

    @Override
    public String writeNote(List<IndexUnit> segments) {
        return post("/notes", MediaType.APPLICATION_JSON, Map.of("segments", segments), Written.class).markdown();
    }

    @Override
    public void index(long fileId, IndexRequest request) {
        exchange(() -> client.put().uri("/index/{id}", fileId).contentType(MediaType.APPLICATION_JSON)
                .body(request).retrieve().body(Indexed.class));
    }

    @Override
    public void removeIndex(long fileId) {
        exchange(() -> client.delete().uri("/index/{id}", fileId).retrieve().toBodilessEntity());
    }

    @Override
    public List<Hit> search(String query, List<Long> fileIds, int limit) {
        return post("/search", MediaType.APPLICATION_JSON,
                Map.of("query", query, "fileIds", fileIds, "limit", limit), Hits.class).hits();
    }

    @Override
    public Answer answer(String question, List<Long> fileIds) {
        return post("/answer", MediaType.APPLICATION_JSON,
                Map.of("question", question, "fileIds", fileIds), Answer.class);
    }

    @Override
    public List<TranscribedSegment> transcribe(Path audio, List<String> keywords) {
        MultiValueMap<String, Object> parts = file(audio);
        HttpHeaders text = new HttpHeaders();
        text.setContentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8));
        parts.add("keywords", new HttpEntity<>(String.join(",", keywords), text));
        return post("/transcriptions", MediaType.MULTIPART_FORM_DATA, parts, Transcription.class).segments();
    }

    @Override
    public List<ParsedPage> parse(Path document) {
        return post("/documents", MediaType.MULTIPART_FORM_DATA, file(document), Document.class).pages();
    }

    @Override
    public List<String> selectTerms(List<String> documents, List<String> background) {
        return post("/terms", MediaType.APPLICATION_JSON,
                Map.of("documents", documents, "background", background), Terms.class).terms();
    }

    private MultiValueMap<String, Object> file(Path path) {
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("file", new FileSystemResource(path));
        return parts;
    }

    private <T> T post(String uri, MediaType type, Object body, Class<T> response) {
        return exchange(() -> client.post().uri(uri).contentType(type).body(body).retrieve().body(response));
    }

    private <T> T exchange(Supplier<T> call) {
        try {
            return call.get();
        } catch (RestClientResponseException error) {
            Failure failure = null;
            try {
                failure = error.getResponseBodyAs(Failure.class);
            } catch (RuntimeException ignored) {
                // 본문이 JSON 이 아니면 상태 코드만 알린다.
            }
            throw new AiFailedException(failure != null && failure.message() != null
                    ? failure.message()
                    : "AI 서버 오류 (HTTP " + error.getStatusCode().value() + ")");
        } catch (RestClientException error) {
            throw new AiFailedException("AI 서버에 연결하지 못했습니다.");
        }
    }
}
