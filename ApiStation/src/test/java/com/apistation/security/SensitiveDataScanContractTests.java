package com.apistation.security;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensitiveDataScanContractTests {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Test
    void scannerRejectsLiteralCredentialsAndScansProductionClasses() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Path project = Path.of("").toAbsolutePath().normalize();
        Path scanner = project.resolve("ops/security/Invoke-ApiStationSensitiveDataScan.ps1");
        assertTrue(Files.isRegularFile(scanner));

        Path fixture = project.resolve("target/security-scan-fixture");
        Path resources = fixture.resolve("src/main/resources");
        Files.createDirectories(resources);
        Path configuration = resources.resolve("application.yml");
        try {
            Files.writeString(configuration, "password: embedded-synthetic-value", StandardCharsets.UTF_8);
            ProcessResult rejected = run(scanner, fixture, true);
            assertNotEquals(0, rejected.exitCode(),
                    () -> "Literal credential was not rejected; output=" + rejected.safeOutput());

            Files.writeString(configuration, "password: ${SYNTHETIC_PASSWORD_ENV}", StandardCharsets.UTF_8);
            ProcessResult cleanFixture = run(scanner, fixture, true);
            assertEquals(0, cleanFixture.exitCode(),
                    () -> "Environment placeholder was rejected; output=" + cleanFixture.safeOutput());
        } finally {
            Files.deleteIfExists(configuration);
        }

        Path acceptanceDirectory = fixture.resolve("target/release-acceptance");
        Path acceptanceReport = acceptanceDirectory.resolve("release-acceptance.json");
        Files.createDirectories(acceptanceDirectory);
        try {
            Files.writeString(acceptanceReport, "{\"evidence\":\"StrongPass123!\"}", StandardCharsets.UTF_8);
            ProcessResult rejectedReport = run(scanner, fixture, false);
            assertNotEquals(0, rejectedReport.exitCode(),
                    () -> "Sensitive release acceptance report was not rejected; output="
                            + rejectedReport.safeOutput());

            Files.writeString(acceptanceReport, "{\"softwareReleaseCandidate\":\"ACCEPTED\"}",
                    StandardCharsets.UTF_8);
            ProcessResult cleanReport = run(scanner, fixture, false);
            assertEquals(0, cleanReport.exitCode(),
                    () -> "Whitelisted release acceptance report was rejected; output=" + cleanReport.safeOutput());
        } finally {
            Files.deleteIfExists(acceptanceReport);
        }

        ProcessResult projectScan = run(scanner, project, true);
        assertEquals(0, projectScan.exitCode(),
                () -> "Production source/classes scan failed; output=" + projectScan.safeOutput());
    }

    private static ProcessResult run(Path scanner, Path projectDirectory, boolean sourceAndClassesOnly)
            throws IOException, InterruptedException {
        List<String> command = new java.util.ArrayList<>(List.of(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-File",
                scanner.toString(),
                "-ProjectDirectory",
                projectDirectory.toString()));
        if (sourceAndClassesOnly) {
            command.add("-SourceAndClassesOnly");
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean completed = process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        if (!completed) {
            process.destroyForcibly();
            throw new IllegalStateException("Sensitive-data scan timed out.");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), sanitize(output));
    }

    private static String sanitize(String output) {
        return output.replaceAll("(?i)(password|secret|token|key)\\s*[:=]\\s*\\S+", "$1=[REDACTED]")
                .replaceAll("[\\r\\n]+", " ")
                .strip();
    }

    private record ProcessResult(int exitCode, String safeOutput) {
    }
}
