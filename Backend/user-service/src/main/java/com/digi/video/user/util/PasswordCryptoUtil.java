package com.digi.video.user.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Component
public class PasswordCryptoUtil {

    @Value("${app.security.password-encryption-key:32CharSecretKeyForAesCbc256Bits!}")
    private String secretKey;

    public String decrypt(String encryptedBase64, String ivBase64) {
        if (encryptedBase64 == null || encryptedBase64.isBlank() || ivBase64 == null || ivBase64.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Encrypted password and IV are required");
        }
        try {
            String normalizedKey = normalizeKey32(secretKey);
            byte[] keyBytes = normalizedKey.getBytes(StandardCharsets.UTF_8);
            byte[] ivBytes = Base64.getDecoder().decode(ivBase64);
            byte[] cipherBytes = Base64.getDecoder().decode(encryptedBase64);

            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(ivBytes));
            byte[] plainBytes = cipher.doFinal(cipherBytes);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to decrypt password payload");
        }
    }

    private String normalizeKey32(String key) {
        StringBuilder sb = new StringBuilder(key != null ? key : "");
        while (sb.length() < 32) {
            sb.append('0');
        }
        return sb.substring(0, 32);
    }
}
