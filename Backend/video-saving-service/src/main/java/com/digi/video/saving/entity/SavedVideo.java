package com.digi.video.saving.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "saved_videos")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SavedVideo {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long userId;
    private Long generationJobId;
    private String externalProjectId;
    private String title;

    @Column(columnDefinition = "TEXT")
    private String prompt;

    private Integer durationSeconds;
    private String storagePath;
    private Long fileSizeBytes;
    private LocalDateTime savedAt;

    @PrePersist
    public void onCreate() {
        this.savedAt = LocalDateTime.now();
    }
}
