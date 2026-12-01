package com.koknote;

import static org.assertj.core.api.Assertions.assertThat;

import com.koknote.web.LocalOnlyFilter;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LocalOnlyFilterTest {

    private final LocalOnlyFilter filter = new LocalOnlyFilter(new KoknoteProperties(
            null, null, null, null, Duration.ZERO, 0, List.of("http://localhost:5173"), false));

    private int status(String host, String origin) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Host", host);
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void onlyLocalRequestsPass() throws Exception {
        assertThat(status("localhost:8080", null)).isEqualTo(200);
        assertThat(status("127.0.0.1:8080", "http://localhost:5173")).isEqualTo(200);
        assertThat(status("evil.example:8080", null)).isEqualTo(403);
        assertThat(status("localhost:8080", "https://evil.example")).isEqualTo(403);
    }
}
