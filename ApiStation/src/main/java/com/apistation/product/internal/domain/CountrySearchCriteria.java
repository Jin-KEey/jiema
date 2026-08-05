package com.apistation.product.internal.domain;

import com.apistation.product.api.CountryStatus;

public record CountrySearchCriteria(String keyword, CountryStatus status) {
}
