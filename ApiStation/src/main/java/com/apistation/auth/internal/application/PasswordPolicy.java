package com.apistation.auth.internal.application;

import java.util.regex.Pattern;

public final class PasswordPolicy {

    public static final int MINIMUM_LENGTH = 8;
    public static final int MAXIMUM_LENGTH = 72;
    public static final String STRONG_PASSWORD_REGEX =
            "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9])[\\x21-\\x7E]+$";
    public static final String VALIDATION_MESSAGE =
            "密码必须使用可见 ASCII 字符，并包含大写字母、小写字母、数字和特殊字符";

    private static final Pattern STRONG_PASSWORD = Pattern.compile(STRONG_PASSWORD_REGEX);

    private PasswordPolicy() {
    }

    public static boolean isStrong(String password) {
        return password != null
                && password.length() >= MINIMUM_LENGTH
                && password.length() <= MAXIMUM_LENGTH
                && STRONG_PASSWORD.matcher(password).matches();
    }
}
