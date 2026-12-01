package com.koknote.web;

import com.koknote.KoknoteProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 로그인 기능이 없는 동안 이 컴퓨터에서 온 요청만 받는다. 웹 페이지가 내 컴퓨터의 서버를 몰래 부르는 것
 * (DNS 리바인딩 포함)을 Host 와 Origin 확인으로 막는다. 배포하기 전에 인증으로 바꿔야 한다.
 */
@Component
public class LocalOnlyFilter extends OncePerRequestFilter {

    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

    private final Set<String> allowedOrigins;

    public LocalOnlyFilter(KoknoteProperties properties) {
        this.allowedOrigins = Set.copyOf(properties.allowedOrigins());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getHeader("Host");
        String origin = request.getHeader("Origin");
        boolean localHost = host != null && LOCAL_HOSTS.contains(host.replaceFirst(":\\d+$", ""));
        if (!localHost || (origin != null && !allowedOrigins.contains(origin))) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }
}
