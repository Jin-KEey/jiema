package com.apistation.provider.internal.domain;

import com.apistation.provider.api.SmsProviderException;

import java.util.List;

public interface ProviderHistoryReader {

    List<ProviderReconciliationSource> readPage(String language, int page)
            throws SmsProviderException;
}
