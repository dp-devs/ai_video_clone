package com.digi.video.generation.controller;

import com.digi.video.generation.dto.DirectorModels.DirectorRequest;
import com.digi.video.generation.dto.DirectorModels.StoryboardResponse;
import com.digi.video.generation.service.VideoDirectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/videos/director")
@RequiredArgsConstructor
public class VideoDirectorController {

    private final VideoDirectorAgent directorAgent;

    @PostMapping("/plan")
    public ResponseEntity<StoryboardResponse> planVideo(@RequestBody DirectorRequest request) {
        if (request.idea() == null || request.idea().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(directorAgent.createStoryboard(request));
    }
}