package com.digi.video.generation.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "video_generation_jobs")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class VideoGenerationJob {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long userId;
    private String externalProjectId;

    @JsonIgnore
    private String activeApiKey; // Tracks which Magic Hour API key owns the active segment
    private String name;

    @Column(columnDefinition = "TEXT")
    private String prompt;

    private String model;
    private String resolution;
    private String aspectRatio;
    private Boolean audio;
    private Integer durationSeconds;
    private Integer totalSegments;
    private Integer completedSegments;
    private Integer consecutiveI2vCount;

    @Column(columnDefinition = "TEXT")
    private String currentSceneSummary;

    private String workDirPath;
    private Integer creditsCharged;
    private String status;

    @Column(columnDefinition = "TEXT")
    private String downloadUrl;

    private LocalDateTime createdAt;

    @PrePersist
    public void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.totalSegments == null) this.totalSegments = 1;
        if (this.completedSegments == null) this.completedSegments = 0;
        if (this.consecutiveI2vCount == null) this.consecutiveI2vCount = 0;
    }
}
