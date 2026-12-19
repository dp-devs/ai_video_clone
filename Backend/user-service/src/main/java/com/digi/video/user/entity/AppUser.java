package com.digi.video.user.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "users")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AppUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String email;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String role; // "USER" or "ADMIN"

    @Column(nullable = false)
    private Integer remainingCredits;

    @Column(nullable = false)
    private Integer totalCreditsUsed;

    private LocalDateTime createdAt;

    @PrePersist
    public void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.remainingCredits == null) this.remainingCredits = 400; // Default starter credits
        if (this.totalCreditsUsed == null) this.totalCreditsUsed = 0;
        if (this.role == null) this.role = "USER";
    }
}
