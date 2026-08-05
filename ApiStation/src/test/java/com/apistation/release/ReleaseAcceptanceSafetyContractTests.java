package com.apistation.release;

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

class ReleaseAcceptanceSafetyContractTests {

    private static final Duration TIMEOUT = Duration.ofSeconds(45);

    @Test
    void windowsWrapperPropagatesPesterFailureAndRunsReleaseAcceptanceContracts() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Path project = Path.of("").toAbsolutePath().normalize();
        Path wrapper = project.resolve("ops/release/Test-ApiStationReleaseAcceptance.ps1");
        assertTrue(Files.isRegularFile(wrapper));

        Path fixtureDirectory = project.resolve("target/release-acceptance-contract-fixtures");
        Files.createDirectories(fixtureDirectory);
        Path failingTest = fixtureDirectory.resolve("SyntheticFailure.Tests.ps1");
        Files.writeString(
                failingTest,
                "Describe 'synthetic wrapper failure' { It 'fails' { $true | Should Be $false } }",
                StandardCharsets.UTF_8);
        try {
            ProcessResult failed = run(wrapper, List.of("-TestPath", failingTest.toString()));
            assertNotEquals(0, failed.exitCode(),
                    () -> "Pester failure was not propagated; output=" + failed.safeOutput());
        } finally {
            Files.deleteIfExists(failingTest);
        }

        ProcessResult passed = run(wrapper, List.of());
        assertEquals(0, passed.exitCode(),
                () -> "Release acceptance contracts failed; output=" + passed.safeOutput());
    }

    private static ProcessResult run(Path wrapper, List<String> arguments)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder();
        builder.command().addAll(List.of(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-File",
                wrapper.toString()));
        builder.command().addAll(arguments);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean completed = process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        if (!completed) {
            process.destroyForcibly();
            throw new IllegalStateException("Release acceptance contract wrapper timed out.");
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
