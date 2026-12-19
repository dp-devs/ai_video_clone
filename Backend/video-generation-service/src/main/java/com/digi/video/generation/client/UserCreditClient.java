package com.digi.video.generation.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.Map;

@FeignClient(name = "user-service", url = "${services.user-service-url}")
public interface UserCreditClient {
    @PostMapping("/internal/credits/{userId}/deduct")
    Map<String, Object> deductCredits(@PathVariable("userId") Long userId, @RequestParam("amount") Integer amount);

    @PostMapping("/internal/credits/{userId}/refund")
    Map<String, Object> refundCredits(@PathVariable("userId") Long userId, @RequestParam("amount") Integer amount);
}
