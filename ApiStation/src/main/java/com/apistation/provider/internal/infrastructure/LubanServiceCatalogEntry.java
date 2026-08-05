package com.apistation.provider.internal.infrastructure;

import java.math.BigDecimal;

record LubanServiceCatalogEntry(
        String serviceId,
        String provider,
        BigDecimal cost) {
}
