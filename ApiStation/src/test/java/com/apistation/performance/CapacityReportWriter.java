package com.apistation.performance;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CapacityReportWriter {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Set<String> ENVIRONMENT_FIELDS = Set.of(
            "baselineScope",
            "javaVersion",
            "os",
            "availableProcessors",
            "maxHeapBytes",
            "mysqlVersion",
            "redisVersion",
            "hikariMaximumPoolSize",
            "virtualThreads",
            "writeProfile",
            "readProfile",
            "hotKeyProfile",
            "clientIsolationProfile",
            "subjectIsolationProfile");
    private static final Set<String> PROFILE_FIELDS = Set.of(
            "warmupOperations",
            "operations",
            "concurrency",
            "minimumThroughputPerSecond",
            "maximumP95Millis",
            "maximumP99Millis",
            "maximumErrorRate");
    private static final Set<String> INVARIANT_FIELDS = Set.of(
            "idempotentReplaySingleOrder",
            "singleCancellationTransitionAndUnfreeze",
            "contentionNeverOverdraws",
            "allBalancesNonNegative",
            "orderHistoryFundsReferencesMatched",
            "exactAllowedAndRejectedCounts",
            "atomicCounterEqualsOperations",
            "ttlBoundedByConfiguredWindow",
            "clientCountersRemainIsolated",
            "subjectCountersRemainIsolated");

    private CapacityReportWriter() {
    }

    public static void deleteExisting(String fileName) throws IOException {
        validateFileName(fileName);
        Path directory = Path.of("target", "performance").toAbsolutePath().normalize();
        Files.deleteIfExists(directory.resolve(fileName));
        Files.deleteIfExists(directory.resolve(fileName + ".partial"));
    }

    public static Path write(
            String fileName,
            String dependency,
            Map<String, Object> environment,
            List<LoadResult> scenarios,
            Map<String, Object> invariants) throws IOException {
        validateFileName(fileName);
        if (dependency == null || !dependency.matches("[A-Z][A-Z0-9_]{0,31}")) {
            throw new IllegalArgumentException("capacity report identity is invalid");
        }
        validateEnvironment(environment);
        validateInvariants(invariants);
        Path directory = Path.of("target", "performance").toAbsolutePath().normalize();
        Files.createDirectories(directory);
        Path report = directory.resolve(fileName);
        Path partial = directory.resolve(fileName + ".partial");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("formatVersion", 1);
        body.put("task", "P7-006");
        body.put("generatedAtUtc", Instant.now().toString());
        body.put("dependency", dependency);
        body.put("environment", Map.copyOf(environment));
        body.put("scenarios", scenarios.stream().map(LoadResult::safeReport).toList());
        body.put("invariants", Map.copyOf(invariants));
        OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(partial.toFile(), body);
        try {
            Files.move(partial, report, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(partial, report, StandardCopyOption.REPLACE_EXISTING);
        }
        return report;
    }

    private static void validateFileName(String fileName) {
        if (fileName == null || !fileName.matches("p7-006-[a-z0-9-]+\\.json")) {
            throw new IllegalArgumentException("capacity report file name is invalid");
        }
    }

    private static void validateEnvironment(Map<String, Object> environment) {
        if (environment == null || environment.isEmpty()
                || !ENVIRONMENT_FIELDS.containsAll(environment.keySet())) {
            throw new IllegalArgumentException("capacity report environment fields are not whitelisted");
        }
        environment.forEach((name, value) -> {
            if (value instanceof Map<?, ?> profile) {
                if (profile.isEmpty() || !PROFILE_FIELDS.containsAll(profile.keySet())
                        || profile.values().stream().anyMatch(item -> !(item instanceof Number))) {
                    throw new IllegalArgumentException("capacity report profile fields are not whitelisted");
                }
            } else if (value instanceof String text) {
                if (!text.matches("[A-Za-z0-9 ._()+\\-]{1,128}")) {
                    throw new IllegalArgumentException("capacity report environment value is unsafe");
                }
            } else if (!(value instanceof Number) && !(value instanceof Boolean)) {
                throw new IllegalArgumentException("capacity report environment value type is unsafe");
            }
        });
    }

    private static void validateInvariants(Map<String, Object> invariants) {
        if (invariants == null || invariants.isEmpty()
                || !INVARIANT_FIELDS.containsAll(invariants.keySet())
                || invariants.values().stream().anyMatch(value -> !Boolean.TRUE.equals(value))) {
            throw new IllegalArgumentException("capacity report invariants are not verified or whitelisted");
        }
    }
}
