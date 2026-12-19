package com.digi.video.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class ServiceHealthController {

    private final WebClient webClient;

    @Value("${services.user-service-url:http://user-service:8081}")
    private String userServiceUrl;

    @Value("${services.video-gen-service-url:http://video-generation-service:8082}")
    private String videoGenServiceUrl;

    @Value("${services.video-saving-service-url:http://video-saving-service:8083}")
    private String videoSavingServiceUrl;

    @Value("${services.elasticsearch-url:http://elasticsearch:9200}")
    private String elasticsearchUrl;

    @Value("${services.kibana-url:http://kibana:5601}")
    private String kibanaUrl;

    public ServiceHealthController(WebClient.Builder webClientBuilder) {
        this.webClient = webClientBuilder.build();
    }

    @GetMapping("/api/system/health")
    public Mono<Map<String, Object>> checkAllServices() {
        List<ServiceTarget> targets = List.of(
                new ServiceTarget("User Service", userServiceUrl + "/actuator/health", "core"),
                new ServiceTarget("Video Generation Service", videoGenServiceUrl + "/actuator/health", "core"),
                new ServiceTarget("Video Saving Service", videoSavingServiceUrl + "/actuator/health", "core"),
                new ServiceTarget("Elasticsearch", elasticsearchUrl + "/_cluster/health", "logging"),
                new ServiceTarget("Kibana", kibanaUrl + "/api/status", "logging")
        );

        Map<String, Object> gatewayEntry = new LinkedHashMap<>();
        gatewayEntry.put("name", "API Gateway");
        gatewayEntry.put("category", "core");
        gatewayEntry.put("status", "UP");
        gatewayEntry.put("responseTimeMs", 0L);

        return Flux.fromIterable(targets)
                .flatMapSequential(this::pingService)
                .collectList()
                .map(list -> {
                    list.add(0, gatewayEntry);
                    boolean allCoreUp = list.stream()
                            .filter(m -> "core".equals(m.get("category")))
                            .allMatch(m -> "UP".equals(m.get("status")));
                    boolean allUp = list.stream().allMatch(m -> "UP".equals(m.get("status")));

                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("overallStatus", allUp ? "ALL_UP" : (allCoreUp ? "CORE_UP" : "DEGRADED"));
                    resp.put("checkedAt", Instant.now().toString());
                    resp.put("services", list);
                    return resp;
                });
    }

    private Mono<Map<String, Object>> pingService(ServiceTarget target) {
        long start = System.currentTimeMillis();
        return webClient.get()
                .uri(target.url())
                .retrieve()
                .toBodilessEntity()
                .timeout(Duration.ofSeconds(4))
                .map(entity -> {
                    boolean up = entity.getStatusCode().is2xxSuccessful();
                    return buildEntry(target, up ? "UP" : "DOWN", System.currentTimeMillis() - start, null);
                })
                .onErrorResume(err -> Mono.just(
                        buildEntry(target, "DOWN", System.currentTimeMillis() - start, err.getMessage())
                ));
    }

    private Map<String, Object> buildEntry(ServiceTarget target, String status, long ms, String error) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", target.name());
        map.put("category", target.category());
        map.put("status", status);
        map.put("responseTimeMs", ms);
        if (error != null) {
            map.put("detail", error);
        }
        return map;
    }

    private record ServiceTarget(String name, String url, String category) {}
}
