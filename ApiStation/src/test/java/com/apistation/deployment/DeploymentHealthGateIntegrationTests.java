package com.apistation.deployment;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DeploymentHealthGateIntegrationTests {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    @Test
    void powershellGateAcceptsMinimalUpAndRejectsComponentDisclosure() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        AtomicReference<String> payload = new AtomicReference<>("{\"status\":\"UP\"}");
        AtomicInteger statusCode = new AtomicInteger(200);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/actuator/health", exchange -> respond(exchange, statusCode.get(), payload.get()));
        server.start();
        try {
            String healthUri = "http://127.0.0.1:" + server.getAddress().getPort() + "/actuator/health";
            ProcessResult healthy = runHealthGate(healthUri);
            assertEquals(0, healthy.exitCode(),
                    () -> "Minimal UP health response was rejected; output=" + healthy.safeOutput());

            payload.set("{\"status\":\"UP\",\"components\":{\"db\":{\"status\":\"UP\"}}}");
            ProcessResult disclosed = runHealthGate(healthUri);
            assertNotEquals(0, disclosed.exitCode(),
                    "A health response containing component details must be rejected.");

            statusCode.set(503);
            payload.set("{\"status\":\"DOWN\"}");
            ProcessResult down = runHealthGate(healthUri);
            assertNotEquals(0, down.exitCode(), "A DOWN health response must be rejected.");
        } finally {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange exchange, int statusCode, String payload) throws IOException {
        byte[] body = payload.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private static ProcessResult runHealthGate(String healthUri) throws IOException, InterruptedException {
        Path project = Path.of("").toAbsolutePath().normalize();
        Path module = project.resolve("ops/deployment/ApiStation.Deployment.psm1");
        String command = "$ErrorActionPreference='Stop'; Import-Module '"
                + escapePowerShell(module.toString())
                + "' -Force -DisableNameChecking; Test-ApiStationReleaseHealth -HealthUri '"
                + escapePowerShell(healthUri)
                + "' -TimeoutSeconds 5 | Out-Null";
        Process process = new ProcessBuilder(List.of(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-Command",
                command))
                .redirectErrorStream(true)
                .start();
        boolean completed = process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        if (!completed) {
            process.destroyForcibly();
            throw new IllegalStateException("Deployment health gate timed out.");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), sanitize(output));
    }

    private static String escapePowerShell(String value) {
        return value.replace("'", "''");
    }

    private static String sanitize(String output) {
        return output.replaceAll("(?i)(password|secret|token|key)\\s*[:=]\\s*\\S+", "$1=[REDACTED]")
                .replaceAll("[\\r\\n]+", " ")
                .strip();
    }

    private record ProcessResult(int exitCode, String safeOutput) {
    }
}
