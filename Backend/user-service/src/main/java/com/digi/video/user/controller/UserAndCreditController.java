package com.digi.video.user.controller;

import com.digi.video.user.entity.AppUser;
import com.digi.video.user.repository.UserRepository;
import com.digi.video.user.util.PasswordCryptoUtil;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class UserAndCreditController {

    private final UserRepository userRepository;
    private final PasswordCryptoUtil passwordCryptoUtil;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${app.security.google-client-id:}")
    private String googleClientId;

    @PostMapping("/api/auth/register")
    public Map<String, Object> register(@RequestBody AuthRequest req) {
        if (req.getEmail() == null || req.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }
        if (userRepository.findByEmail(req.getEmail().trim().toLowerCase()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email already registered");
        }

        String plainPassword = passwordCryptoUtil.decrypt(req.getEncryptedPassword(), req.getIv());
        if (plainPassword.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters");
        }

        AppUser user = AppUser.builder()
                .email(req.getEmail().trim().toLowerCase())
                .passwordHash(passwordEncoder.encode(plainPassword))
                .role("USER")
                .remainingCredits(400)
                .totalCreditsUsed(0)
                .build();
        userRepository.save(user);
        return Map.of(
                "userId", user.getId(),
                "email", user.getEmail(),
                "role", user.getRole(),
                "remainingCredits", user.getRemainingCredits()
        );
    }

    @PostMapping("/api/auth/login")
    public Map<String, String> login(@RequestBody AuthRequest req) {
        if (req.getEmail() == null || req.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }

        String plainPassword = passwordCryptoUtil.decrypt(req.getEncryptedPassword(), req.getIv());

        AppUser user = userRepository.findByEmail(req.getEmail().trim().toLowerCase())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));

        if (!"ADMIN".equalsIgnoreCase(user.getRole())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Regular users must sign in with Google"
            );
        }

        if (!passwordEncoder.matches(plainPassword, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        return Map.of(
                "token", generateJwt(user),
                "role", user.getRole(),
                "email", user.getEmail()
        );
    }

    @PostMapping("/api/auth/google")
    @SuppressWarnings("unchecked")
    public Map<String, String> googleLogin(@RequestBody GoogleAuthRequest req) {
        if (req.getIdToken() == null || req.getIdToken().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google ID token is required");
        }

        Map<String, Object> tokenInfo;
        try {
            tokenInfo = restTemplate.getForObject(
                    "https://oauth2.googleapis.com/tokeninfo?id_token=" + req.getIdToken(),
                    Map.class
            );
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired Google token");
        }

        if (tokenInfo == null || tokenInfo.get("email") == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Google token payload");
        }

        if (googleClientId != null && !googleClientId.isBlank()) {
            String aud = String.valueOf(tokenInfo.get("aud"));
            if (!googleClientId.equals(aud)) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google token audience mismatch");
            }
        }

        String emailVerified = String.valueOf(tokenInfo.getOrDefault("email_verified", "false"));
        if (!"true".equalsIgnoreCase(emailVerified)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google email is not verified");
        }

        String email = String.valueOf(tokenInfo.get("email")).trim().toLowerCase();

        AppUser user = userRepository.findByEmail(email).orElseGet(() -> {
            AppUser newUser = AppUser.builder()
                    .email(email)
                    .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString()))
                    .role("USER")
                    .remainingCredits(400)
                    .totalCreditsUsed(0)
                    .build();
            return userRepository.save(newUser);
        });

        return Map.of(
                "token", generateJwt(user),
                "role", user.getRole(),
                "email", user.getEmail()
        );
    }

    private String generateJwt(AppUser user) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("email", user.getEmail())
                .claim("role", user.getRole())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 86400000))
                .signWith(key)
                .compact();
    }

    @GetMapping("/api/credits/balance")
    public Map<String, Object> getMyCreditBalance(@RequestHeader("X-User-Id") Long userId) {
        AppUser user = getUserOrThrow(userId);
        return Map.of(
                "userId", user.getId(),
                "email", user.getEmail(),
                "remainingCredits", user.getRemainingCredits(),
                "totalCreditsUsed", user.getTotalCreditsUsed()
        );
    }

    @PostMapping("/internal/credits/{userId}/deduct")
    @Transactional
    public Map<String, Object> deductCredits(@PathVariable Long userId, @RequestParam Integer amount) {
        AppUser user = getUserOrThrow(userId);
        if (user.getRemainingCredits() < amount) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Insufficient user credits");
        }
        user.setRemainingCredits(user.getRemainingCredits() - amount);
        user.setTotalCreditsUsed(user.getTotalCreditsUsed() + amount);
        userRepository.save(user);
        return Map.of("userId", user.getId(), "remainingCredits", user.getRemainingCredits());
    }

    @PostMapping("/internal/credits/{userId}/refund")
    @Transactional
    public Map<String, Object> refundCredits(@PathVariable Long userId, @RequestParam Integer amount) {
        AppUser user = getUserOrThrow(userId);
        user.setRemainingCredits(user.getRemainingCredits() + amount);
        user.setTotalCreditsUsed(Math.max(0, user.getTotalCreditsUsed() - amount));
        userRepository.save(user);
        return Map.of("userId", user.getId(), "remainingCredits", user.getRemainingCredits());
    }

    @GetMapping("/api/admin/users")
    public List<UserSummaryDto> getAllUsersForAdmin() {
        return userRepository.findAll().stream()
                .map(u -> new UserSummaryDto(u.getId(), u.getEmail(), u.getRole(), u.getRemainingCredits(), u.getTotalCreditsUsed()))
                .toList();
    }

    @GetMapping("/api/admin/users/{userId}")
    public UserSummaryDto getSingleUserForAdmin(@PathVariable Long userId) {
        AppUser u = getUserOrThrow(userId);
        return new UserSummaryDto(u.getId(), u.getEmail(), u.getRole(), u.getRemainingCredits(), u.getTotalCreditsUsed());
    }

    @PostMapping("/api/admin/users/{userId}/credits/add")
    @Transactional
    public UserSummaryDto addCreditsByAdmin(@PathVariable Long userId, @RequestParam Integer creditsToAdd) {
        AppUser u = getUserOrThrow(userId);
        u.setRemainingCredits(u.getRemainingCredits() + creditsToAdd);
        userRepository.save(u);
        return new UserSummaryDto(u.getId(), u.getEmail(), u.getRole(), u.getRemainingCredits(), u.getTotalCreditsUsed());
    }

    @PutMapping("/api/admin/users/{userId}")
    @Transactional
    public UserSummaryDto updateUserByAdmin(@PathVariable Long userId, @RequestBody AdminUserUpdateRequest req) {
        AppUser u = getUserOrThrow(userId);
        if (req.getRemainingCredits() != null) {
            if (req.getRemainingCredits() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Credits cannot be negative");
            }
            u.setRemainingCredits(req.getRemainingCredits());
        }
        if (req.getRole() != null && !req.getRole().isBlank()) {
            String normalizedRole = req.getRole().trim().toUpperCase();
            if (!normalizedRole.equals("USER") && !normalizedRole.equals("ADMIN")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be USER or ADMIN");
            }
            u.setRole(normalizedRole);
        }
        userRepository.save(u);
        return new UserSummaryDto(u.getId(), u.getEmail(), u.getRole(), u.getRemainingCredits(), u.getTotalCreditsUsed());
    }

    private AppUser getUserOrThrow(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    @Data
    public static class AuthRequest {
        private String email;
        private String encryptedPassword;
        private String iv;
    }

    @Data
    public static class GoogleAuthRequest {
        private String idToken;
    }

    @Data
    public static class AdminUserUpdateRequest {
        private Integer remainingCredits;
        private String role;
    }

    public record UserSummaryDto(Long id, String email, String role, Integer remainingCredits, Integer totalCreditsUsed) {}
}
