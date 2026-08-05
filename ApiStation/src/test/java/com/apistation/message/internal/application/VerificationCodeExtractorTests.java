package com.apistation.message.internal.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerificationCodeExtractorTests {

    @Test
    void extractsOneStandaloneFourToTenDigitCandidate() {
        assertEquals("654321", VerificationCodeExtractor.extract(
                "您的验证码是 654321，请勿转发").orElseThrow());
        assertEquals("1234", VerificationCodeExtractor.extract("code=1234").orElseThrow());
    }

    @Test
    void rejectsAmbiguousOrNonStandaloneCandidates() {
        assertTrue(VerificationCodeExtractor.extract("验证码 123456，金额 9876").isEmpty());
        assertTrue(VerificationCodeExtractor.extract("编号 12345678901").isEmpty());
        assertTrue(VerificationCodeExtractor.extract("没有数字验证码").isEmpty());
    }
}
