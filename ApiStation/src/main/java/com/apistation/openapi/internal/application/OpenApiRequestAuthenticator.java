package com.apistation.openapi.internal.application;

import com.apistation.openapi.internal.domain.ApiClientSecretCipher;
import com.apistation.openapi.internal.domain.ApiRequestNonceRepository;
import com.apistation.openapi.internal.domain.ApiRequestNonceReservation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;

import static com.apistation.openapi.internal.application.OpenApiAuthenticationException.Reason;

@Service
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
public class OpenApiRequestAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(OpenApiRequestAuthenticator.class);
    private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{7,63}");
    private static final Pattern NONCE = Pattern.compile("[A-Za-z0-9_-]{16,128}");
    private static final Pattern SIGNATURE = Pattern.compile("[0-9a-f]{64}");
    private static final HexFormat HEX = HexFormat.of();

    private final ApiClientAuthenticationLoader clientLoader;
    private final ApiClientSecretCipher secretCipher;
    private final ApiRequestNonceRepository nonceRepository;
    private final OpenApiAuthenticationPolicy policy;

    public OpenApiRequestAuthenticator(
            ApiClientAuthenticationLoader clientLoader,
            ApiClientSecretCipher secretCipher,
            ApiRequestNonceRepository nonceRepository,
            OpenApiAuthenticationPolicy policy) {
        this.clientLoader = clientLoader;
        this.secretCipher = secretCipher;
        this.nonceRepository = nonceRepository;
        this.policy = policy;
    }

    public ApiClientPrincipal authenticate(SignedOpenApiRequest request) {
        Instant now = Instant.now();
        validateShape(request);
        Instant requestedAt = parseTimestamp(request.timestamp());
        if (requestedAt.isBefore(now.minus(policy.allowedClockSkew()))
                || requestedAt.isAfter(now.plus(policy.allowedClockSkew()))) {
            throw rejected(Reason.TIMESTAMP_OUT_OF_WINDOW);
        }
        LocalDateTime localNow = LocalDateTime.ofInstant(now, ZoneId.systemDefault());
        ApiClientAuthenticationMaterial client;
        try {
            client = clientLoader.loadActive(request.clientId(), localNow)
                    .orElseThrow(() -> rejected(Reason.CLIENT_UNAVAILABLE));
        } catch (DataAccessException exception) {
            throw rejected(Reason.DEPENDENCY_UNAVAILABLE);
        }
        verifySignature(client, request);
        if (!client.ipWhitelist().allows(request.sourceIp())) {
            throw rejected(Reason.SOURCE_IP_DENIED);
        }
        ApiRequestNonceReservation reservation;
        try {
            reservation = nonceRepository.reserve(
                    client.apiClientId(),
                    client.userId(),
                    client.clientId(),
                    client.version(),
                    request.nonce(),
                    request.canonicalRequest().requestHash(),
                    localNow,
                    localNow.plus(policy.nonceRetention()));
        } catch (DataAccessException exception) {
            throw rejected(Reason.DEPENDENCY_UNAVAILABLE);
        }
        if (reservation == ApiRequestNonceReservation.REPLAY) {
            throw rejected(Reason.REPLAY);
        }
        if (reservation != ApiRequestNonceReservation.ACCEPTED) {
            throw rejected(Reason.CLIENT_UNAVAILABLE);
        }
        try {
            nonceRepository.markClientUsed(
                    client.apiClientId(),
                    client.userId(),
                    client.clientId(),
                    client.version(),
                    localNow);
        } catch (DataAccessException exception) {
            log.warn("openapi_last_used_update_failed");
        }
        return new ApiClientPrincipal(
                client.apiClientId(),
                client.userId(),
                client.clientId(),
                client.rateLimitPerMinute());
    }

    private static void validateShape(SignedOpenApiRequest request) {
        if (request == null || request.canonicalRequest() == null
                || request.algorithm() == null
                || !OpenApiRequestCanonicalizer.ALGORITHM.equals(request.algorithm())
                || request.clientId() == null || !CLIENT_ID.matcher(request.clientId()).matches()
                || request.nonce() == null || !NONCE.matcher(request.nonce()).matches()
                || request.signature() == null || !SIGNATURE.matcher(request.signature()).matches()) {
            throw rejected(Reason.MALFORMED);
        }
    }

    private static Instant parseTimestamp(String timestamp) {
        if (timestamp == null || !timestamp.matches("[0-9]{1,12}")) {
            throw rejected(Reason.MALFORMED);
        }
        try {
            return Instant.ofEpochSecond(Long.parseLong(timestamp));
        } catch (RuntimeException exception) {
            throw rejected(Reason.MALFORMED);
        }
    }

    private void verifySignature(
            ApiClientAuthenticationMaterial client,
            SignedOpenApiRequest request) {
        char[] secret;
        try {
            secret = secretCipher.decrypt(
                    client.clientId(), client.userId(), client.protectedSecret());
        } catch (RuntimeException exception) {
            throw rejected(Reason.SECRET_UNAVAILABLE);
        }
        byte[] secretBytes = null;
        byte[] expected = null;
        byte[] supplied = null;
        try {
            secretBytes = utf8(secret);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            expected = mac.doFinal(request.canonicalRequest().value()
                    .getBytes(StandardCharsets.UTF_8));
            supplied = HEX.parseHex(request.signature());
            if (!MessageDigest.isEqual(expected, supplied)) {
                throw rejected(Reason.SIGNATURE_MISMATCH);
            }
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            if (exception instanceof OpenApiAuthenticationException authenticationException) {
                throw authenticationException;
            }
            throw rejected(Reason.SECRET_UNAVAILABLE);
        } finally {
            Arrays.fill(secret, '\0');
            wipe(secretBytes);
            wipe(expected);
            wipe(supplied);
        }
    }

    private static byte[] utf8(char[] value) {
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(value));
            byte[] result = new byte[encoded.remaining()];
            encoded.get(result);
            if (encoded.hasArray()) {
                Arrays.fill(encoded.array(), (byte) 0);
            }
            return result;
        } catch (CharacterCodingException exception) {
            throw rejected(Reason.SECRET_UNAVAILABLE);
        }
    }

    private static OpenApiAuthenticationException rejected(Reason reason) {
        return OpenApiAuthenticationException.rejected(reason);
    }

    private static void wipe(byte[] value) {
        if (value != null) {
            Arrays.fill(value, (byte) 0);
        }
    }
}
