package com.digi.video.generation.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "video_generation_scenes", indexes = {
        @Index(name = "idx_video_scenes_job_id", columnList = "jobId")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class VideoScene {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long jobId;

    @Column(nullable = false)
    private Integer sceneIndex; // 0-based order

    @Column(nullable = false)
    private Integer sceneNumber; // 1-based display number

    private Integer durationSeconds;

    @Column(columnDefinition = "TEXT")
    private String prompt;

    @Column(columnDefinition = "TEXT")
    private String actionSummary;

    private Boolean freshAnchor; // True -> T2V anchor, False -> Last-frame I2V chain

    private String externalProjectId;

    @JsonIgnore
    private String apiKeyUsed;

    private String status; // PENDING, QUEUED, RENDERING, COMPLETE, FAILED

    private String clipPath;

    @Column(columnDefinition = "TEXT")
    private String downloadUrl;

    private Integer retryCount;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist
    public void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
        if (this.durationSeconds == null) this.durationSeconds = 5;
        if (this.retryCount == null) this.retryCount = 0;
        if (this.freshAnchor == null) this.freshAnchor = Boolean.FALSE;
        if (this.status == null) this.status = "PENDING";
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
