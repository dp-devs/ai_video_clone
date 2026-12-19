package com.digi.video.generation.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestResponseLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestResponseLoggingFilter.class);
    private static final int MAX_PAYLOAD_LENGTH = 2000;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri.startsWith("/actuator/")
                || uri.contains("/stream-file/")
                || uri.endsWith("/download");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        ContentCachingRequestWrapper wrappedRequest = new ContentCachingRequestWrapper(request);
        ContentCachingResponseWrapper wrappedResponse = new ContentCachingResponseWrapper(response);

        String traceId = request.getHeader("X-Trace-Id");
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString();
        }

        Instant startTime = Instant.now();
        MDC.put("traceId", traceId);
        MDC.put("startTime", startTime.toString());
        wrappedResponse.setHeader("X-Trace-Id", traceId);

        try {
            filterChain.doFilter(wrappedRequest, wrappedResponse);
        } finally {
            Instant endTime = Instant.now();
            long durationMs = endTime.toEpochMilli() - startTime.toEpochMilli();

            String reqBody = maskSensitive(
                    new String(wrappedRequest.getContentAsByteArray(), StandardCharsets.UTF_8));
            String resBody = maskSensitive(
                    new String(wrappedResponse.getContentAsByteArray(), StandardCharsets.UTF_8));

            MDC.put("endTime", endTime.toString());
            MDC.put("durationMs", String.valueOf(durationMs));
            MDC.put("httpMethod", request.getMethod());
            MDC.put("path", request.getRequestURI());
            MDC.put("queryString", request.getQueryString() != null ? request.getQueryString() : "");
            MDC.put("statusCode", String.valueOf(wrappedResponse.getStatus()));
            MDC.put("requestBody", reqBody);
            MDC.put("responseBody", resBody);

            log.info("API_TRACE {} {} -> {} ({} ms)",
                    request.getMethod(), request.getRequestURI(), wrappedResponse.getStatus(), durationMs);

            wrappedResponse.copyBodyToResponse();
            MDC.clear();
        }
    }

    private String maskSensitive(String payload) {
        if (payload == null || payload.isBlank()) return "";
        String masked = payload.replaceAll(
                "\"(password|encryptedPassword|iv|idToken|token|apiKey|activeApiKey|backupApiKey|keys)\"\\s*:\\s*\"[^\"]*\"",
                "\"$1\":\"***\"");
        masked = masked.replaceAll("mhk_live_[A-Za-z0-9_-]+", "mhk_live_***");
        masked = masked.replaceAll("sk-ant-[A-Za-z0-9_-]+", "sk-ant-***");
        if (masked.length() > MAX_PAYLOAD_LENGTH) {
            return masked.substring(0, MAX_PAYLOAD_LENGTH) + "...[truncated]";
        }
        return masked;
    }
}
