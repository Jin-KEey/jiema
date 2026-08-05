package com.apistation.deployment;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeploymentConfigurationContractTests {

    private static final Pattern LITERAL_SECRET = Pattern.compile(
            "(?im)^\\s*(password|secret|token|private-key)\\s*:[ \\t]*+(?!\\$\\{)(?!#|$)[^#\\r\\n]+$");

    @Test
    void productionConfigurationIsForwardOnlyAndHealthGated() throws Exception {
        Path project = Path.of("").toAbsolutePath().normalize();
        String common = read(project.resolve("src/main/resources/application.yml"));
        String production = read(project.resolve("src/main/resources/application-prod.yml"));
        String deployment = read(project.resolve("ops/deployment/README.md"));

        assertTrue(common.contains("shutdown: graceful"));
        assertTrue(common.contains("timeout-per-shutdown-phase: 30s"));
        assertTrue(common.contains("probes:\n        enabled: true"));
        assertTrue(common.contains("show-details: never"));
        assertTrue(common.contains("show-components: never"));
        assertTrue(production.contains("ddl-auto: validate"));
        assertTrue(production.contains("baseline-on-migrate: false"));
        assertTrue(production.contains("url: ${DB_URL}"));
        assertTrue(production.contains("password: ${DB_PASSWORD}"));
        assertFalse(LITERAL_SECRET.matcher(production).find(),
                "production configuration must not contain literal secret values");

        assertTrue(deployment.contains("禁止 `flyway clean`"));
        assertTrue(deployment.contains("应用回滚自动降级数据库结构"));
        assertTrue(deployment.contains("不接收数据库密码"));

        List<Path> migrations = Files.list(project.resolve("src/main/resources/db/migration"))
                .filter(Files::isRegularFile)
                .toList();
        for (int version = 1; version <= 10; version++) {
            int current = version;
            assertTrue(migrations.stream().anyMatch(path -> path.getFileName().toString()
                    .startsWith("V" + current + "__")));
        }
    }

    private static String read(Path path) throws Exception {
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
