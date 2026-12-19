package com.digi.video.generation.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Component
public class MagicHourKeyManager {

    private final Path envFilePath;
    private final AtomicReference<List<String>> keyPool = new AtomicReference<>(List.of());
    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);
    private volatile boolean filePersisted = true;

    public MagicHourKeyManager(
            @Value("${magichour.env-file:/app/config/ai-video.env}") String envFile,
            @Value("${magichour.api-keys:}") String initialKeysCsv) {
        this.envFilePath = Paths.get(envFile);

        Set<String> initialSet = new LinkedHashSet<>();
        addCsvKeys(initialSet, initialKeysCsv);
        if (!initialSet.isEmpty()) {
            this.keyPool.set(List.copyOf(initialSet));
        }

        reloadFromFile();
    }

    private void addCsvKeys(Set<String> target, String rawCsv) {
        if (rawCsv == null || rawCsv.isBlank()) {
            return;
        }
        for (String part : rawCsv.split(",")) {
            String trimmed = part.trim().replaceAll("^[\"']|[\"']$", "");
            if (!trimmed.isBlank()) {
                target.add(trimmed);
            }
        }
    }

    public synchronized List<String> getAllConfiguredKeys() {
        if (filePersisted) {
            reloadFromFile();
        }
        return keyPool.get();
    }

    public String getNextKeyRoundRobin() {
        List<String> keys = getAllConfiguredKeys();
        if (keys.isEmpty()) {
            throw new IllegalStateException("No Magic Hour API keys configured in MAGIC_HOUR_API_KEYS.");
        }
        int idx = Math.floorMod(roundRobinIndex.getAndIncrement(), keys.size());
        return keys.get(idx);
    }

    public List<String> getAlternateKeysInOrder(String currentKey) {
        List<String> keys = getAllConfiguredKeys();
        if (keys.size() <= 1) {
            return List.of();
        }
        int startIdx = keys.indexOf(currentKey);
        List<String> alternates = new ArrayList<>(keys.size() - 1);
        for (int offset = 1; offset < keys.size(); offset++) {
            int idx = Math.floorMod((startIdx < 0 ? 0 : startIdx) + offset, keys.size());
            String candidate = keys.get(idx);
            if (!candidate.equals(currentKey)) {
                alternates.add(candidate);
            }
        }
        return alternates;
    }

    public String getCurrentKey() {
        List<String> keys = getAllConfiguredKeys();
        return keys.isEmpty() ? "" : keys.get(0);
    }

    public String bearerToken() {
        return "Bearer " + getCurrentKey();
    }

    public synchronized void overrideInMemoryKeys(List<String> newKeys) {
        if (newKeys == null || newKeys.isEmpty()) {
            return;
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String k : newKeys) {
            addCsvKeys(cleaned, k);
        }
        if (!cleaned.isEmpty()) {
            keyPool.set(List.copyOf(cleaned));
            filePersisted = false;
            log.info("Updated Magic Hour key pool in memory with {} key(s): {}",
                    cleaned.size(), getMaskedActiveKey());
        }
    }

    /**
     * Deploys the exact key list to memory AND persists MAGIC_HOUR_API_KEYS to the server env file.
     * Returns true if persisted to disk, false if applied in-memory only (e.g. read-only mount).
     */
    public synchronized boolean deployKeys(List<String> newKeys) {
        Set<String> cleaned = new LinkedHashSet<>();
        if (newKeys != null) {
            for (String k : newKeys) {
                addCsvKeys(cleaned, k);
            }
        }

        List<String> updatedList = List.copyOf(cleaned);
        keyPool.set(updatedList);
        roundRobinIndex.set(0);

        String csvLine = "MAGIC_HOUR_API_KEYS=" + String.join(",", updatedList);
        boolean persisted = writeKeysToEnvFile(csvLine);
        this.filePersisted = persisted;

        log.info("Deployed {} Magic Hour key(s) (persistedToEnvFile={}): {}",
                updatedList.size(), persisted, getMaskedActiveKey());
        return persisted;
    }

    private boolean writeKeysToEnvFile(String csvLine) {
        try {
            if (!Files.exists(envFilePath)) {
                return false;
            }
            List<String> existingLines = Files.readAllLines(envFilePath, StandardCharsets.UTF_8);
            List<String> newLines = new ArrayList<>();
            boolean replaced = false;

            for (String line : existingLines) {
                if (line.trim().startsWith("MAGIC_HOUR_API_KEYS=")) {
                    newLines.add(csvLine);
                    replaced = true;
                } else {
                    newLines.add(line);
                }
            }
            if (!replaced) {
                newLines.add(csvLine);
            }

            Files.write(envFilePath, newLines, StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            log.warn("Could not persist MAGIC_HOUR_API_KEYS to {} (applied in memory only): {}",
                    envFilePath, e.getMessage());
            return false;
        }
    }

    public synchronized void reloadFromFile() {
        if (!Files.exists(envFilePath)) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(envFilePath, StandardCharsets.UTF_8);
            Set<String> loaded = new LinkedHashSet<>();

            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("MAGIC_HOUR_API_KEYS=")) {
                    addCsvKeys(loaded, trimmed.substring("MAGIC_HOUR_API_KEYS=".length()));
                }
            }

            if (!loaded.isEmpty()) {
                keyPool.set(List.copyOf(loaded));
                filePersisted = true;
            }
        } catch (Exception e) {
            log.debug("Could not reload env file {}: {}", envFilePath, e.getMessage());
        }
    }

    public String getMaskedActiveKey() {
        List<String> keys = getAllConfiguredKeys();
        if (keys.isEmpty()) return "not-set";
        return String.join(" | ", keys.stream().map(MagicHourKeyManager::mask).toList());
    }

    public static String mask(String key) {
        if (key == null || key.length() < 8) return "not-set";
        return key.substring(0, 6) + "..." + key.substring(key.length() - 4);
    }
}