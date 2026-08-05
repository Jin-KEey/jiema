package com.apistation.openapi.internal.application;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiExampleContractTests {

    private static final String CLIENT_ID = "example-client-id";
    private static final String NONCE = "example_nonce_1234567890";
    private static final long TIMESTAMP = 1_800_000_000L;

    @Test
    void java21ExampleCompilesAndMatchesServerCanonicalizerAndHmac() throws Exception {
        Path source = Path.of("docs", "openapi", "ApiStationOpenApiExample.java").toAbsolutePath();
        Path output = Path.of("target", "openapi-example-test-classes").toAbsolutePath();
        Files.createDirectories(output);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "tests must run on a JDK");
        assertEquals(0, compiler.run(null, null, null,
                "-proc:none", "-encoding", "UTF-8", "-d", output.toString(), source.toString()));

        try (URLClassLoader loader = new URLClassLoader(new URL[]{output.toUri().toURL()})) {
            Class<?> example = Class.forName("ApiStationOpenApiExample", true, loader);
            Method canonical = example.getDeclaredMethod(
                    "canonicalRequest", String.class, String.class, String.class, byte[].class,
                    long.class, String.class, String.class);
            canonical.setAccessible(true);
            Method sign = example.getDeclaredMethod("signature", String.class, char[].class);
            sign.setAccessible(true);

            assertVector(canonical, sign,
                    "GET",
                    "/open-api/v1/products",
                    "serviceCode=a+b&countryCode=%E4%B8%AD%E5%9B%BD&serviceCode=a%20b",
                    new byte[0]);
            assertVector(canonical, sign,
                    "POST",
                    "/open-api/v1/orders",
                    null,
                    "{\"skuCode\":\"EXAMPLE-SKU\",\"idempotencyKey\":\"order-example-001\"}"
                            .getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void documentationNeverSuggestsSendingSecretAsAHeaderOrArgument() throws Exception {
        String source = Files.readString(
                Path.of("docs", "openapi", "ApiStationOpenApiExample.java"), StandardCharsets.UTF_8);
        String readme = Files.readString(
                Path.of("docs", "openapi", "README.md"), StandardCharsets.UTF_8);
        assertFalse(source.contains("X-Api-Client-Secret"));
        assertFalse(readme.contains("X-Api-Client-Secret"));
        assertFalse(source.contains("Authorization"));
        assertFalse(readme.contains("--secret"));
        assertTrue(source.contains("APISTATION_EXAMPLE_CLIENT_SECRET"));
        assertTrue(readme.contains("Remove-Item Env:APISTATION_EXAMPLE_CLIENT_SECRET"));
    }

    private static void assertVector(
            Method canonicalMethod,
            Method signatureMethod,
            String method,
            String rawPath,
            String rawQuery,
            byte[] body) throws Exception {
        String exampleCanonical = (String) canonicalMethod.invoke(
                null, method, rawPath, rawQuery, body, TIMESTAMP, NONCE, CLIENT_ID);
        String serverCanonical = OpenApiRequestCanonicalizer.canonicalize(
                method, rawPath, rawQuery, body, Long.toString(TIMESTAMP), NONCE, CLIENT_ID).value();
        assertEquals(serverCanonical, exampleCanonical);

        char[] secret = "non-production-example-secret".toCharArray();
        String exampleSignature = (String) signatureMethod.invoke(null, exampleCanonical, secret);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                "non-production-example-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        assertEquals(HexFormat.of().formatHex(mac.doFinal(
                serverCanonical.getBytes(StandardCharsets.UTF_8))), exampleSignature);
        assertEquals(64, exampleSignature.length());
    }
}
