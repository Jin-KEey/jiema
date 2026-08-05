package com.apistation.product.internal.application;

import com.apistation.product.api.CountryStatus;

public record CountryQuery(String keyword, CountryStatus status, int page, int size) {
}
