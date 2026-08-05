package com.apistation.message.internal.domain;

import java.util.List;

public record EncryptedSmsMessagePage(
        List<EncryptedSmsMessageItem> items,
        long totalElements) {

    public EncryptedSmsMessagePage {
        items = List.copyOf(items);
    }

    @Override
    public String toString() {
        return "EncryptedSmsMessagePage[items=***, totalElements=" + totalElements + "]";
    }
}
