package com.apistation.message.internal.application;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class VerificationCodeExtractor {

    private static final Pattern DIGIT_CODE = Pattern.compile("(?<!\\d)(\\d{4,10})(?!\\d)");

    private VerificationCodeExtractor() {
    }

    static Optional<String> extract(String content) {
        Matcher matcher = DIGIT_CODE.matcher(content);
        Set<String> candidates = new LinkedHashSet<>();
        while (matcher.find()) {
            candidates.add(matcher.group(1));
            if (candidates.size() > 1) {
                return Optional.empty();
            }
        }
        return candidates.stream().findFirst();
    }
}
