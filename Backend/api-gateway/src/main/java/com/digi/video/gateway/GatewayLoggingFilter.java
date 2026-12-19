package com.digi.video.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@Component
public class GatewayLoggingFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(GatewayLoggingFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String existingTraceId = exchange.getRequest().getHeaders().getFirst("X-Trace-Id");
        String traceId = (existingTraceId != null && !existingTraceId.isBlank())
                ? existingTraceId
                : UUID.randomUUID().toString();

        Instant startTime = Instant.now();
        String method = exchange.getRequest().getMethod() != null
                ? exchange.getRequest().getMethod().name()
                : "UNKNOWN";
        String path = exchange.getRequest().getURI().getPath();

        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .header("X-Trace-Id", traceId)
                .build();
        exchange.getResponse().getHeaders().add("X-Trace-Id", traceId);

        return chain.filter(exchange.mutate().request(mutated).build())
                .doFinally(signalType -> {
                    Instant endTime = Instant.now();
                    long durationMs = endTime.toEpochMilli() - startTime.toEpochMilli();
                    int status = exchange.getResponse().getStatusCode() != null
                            ? exchange.getResponse().getStatusCode().value()
                            : 200;

                    MDC.put("traceId", traceId);
                    MDC.put("startTime", startTime.toString());
                    MDC.put("endTime", endTime.toString());
                    MDC.put("durationMs", String.valueOf(durationMs));
                    MDC.put("httpMethod", method);
                    MDC.put("path", path);
                    MDC.put("statusCode", String.valueOf(status));
                    log.info("GATEWAY_TRACE {} {} -> {} ({} ms)", method, path, status, durationMs);
                    MDC.clear();
                });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
