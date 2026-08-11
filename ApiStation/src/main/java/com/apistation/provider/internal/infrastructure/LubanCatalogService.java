package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.ProviderCatalogCountry;
import com.apistation.provider.api.ProviderCatalogReader;
import com.apistation.provider.api.ProviderCatalogServiceItem;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class LubanCatalogService implements ProviderCatalogReader {

    private final LubanApiClient client;
    private final int maxPages;

    LubanCatalogService(LubanApiClient client, LubanProviderProperties properties) {
        this.client = client;
        this.maxPages = properties.catalogMaxPages();
    }

    @Override
    public String providerCode() {
        return LubanApiClient.PROVIDER_CODE;
    }

    List<LubanCountryCatalogEntry> countries() throws SmsProviderException {
        JsonNode items = successItems(client.countries());
        List<LubanCountryCatalogEntry> countries = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        Set<String> countryCodes = new HashSet<>();
        for (JsonNode item : items) {
            long id = positiveLong(item.get("id"), "country.id");
            String countryCode = text(item.get("code"), "country.code", 16);
            if (!ids.add(id)) {
                throw invalidResponse();
            }
            // Luban currently publishes multiple display variants for the same
            // query code (for example USA and USA(Physics), both using US).
            // The List endpoint cannot distinguish those variants, so retain
            // the first stable option instead of rejecting the whole catalog.
            if (!countryCodes.add(countryCode)) {
                continue;
            }
            countries.add(new LubanCountryCatalogEntry(
                    id,
                    text(item.get("name_en"), "country.name_en", 128),
                    localizedName(item),
                    countryCode));
        }
        return List.copyOf(countries);
    }

    List<LubanServiceCatalogEntry> services(
            String country,
            String service,
            String language) throws SmsProviderException {
        List<LubanServiceCatalogEntry> result = new ArrayList<>();
        Set<String> serviceIds = new HashSet<>();
        for (int page = 1; page <= maxPages; page++) {
            JsonNode items = successItems(client.list(country, service, language, page));
            if (items.isEmpty()) {
                return List.copyOf(result);
            }
            for (JsonNode item : items) {
                String serviceId = flexibleIdentifier(item.get("service_id"), "service_id", 128);
                if (!serviceIds.add(serviceId)) {
                    throw invalidResponse();
                }
                result.add(new LubanServiceCatalogEntry(
                        serviceId,
                        text(item.get("service_name"), "service_name", 128),
                        text(item.get("provider"), "provider", 128),
                        money(item.get("cost"))));
            }
        }
        // The unfiltered upstream catalog is intentionally large and may not
        // expose an empty page within our configured safety bound. Returning
        // the bounded candidate set keeps this read-only picker usable; callers
        // can narrow it with the supported service keyword.
        return List.copyOf(result);
    }

    @Override
    public List<ProviderCatalogCountry> catalogCountries() throws SmsProviderException {
        return countries().stream()
                .map(entry -> new ProviderCatalogCountry(
                        entry.id(), entry.callingCode(), entry.nameEn(), entry.nameCn(), entry.callingCode()))
                .toList();
    }

    @Override
    public List<ProviderCatalogServiceItem> catalogServices(
            String country, String service, String language) throws SmsProviderException {
        return services(country, service, language).stream()
                .map(entry -> new ProviderCatalogServiceItem(
                        entry.serviceId(), entry.serviceName(), entry.provider(), entry.cost()))
                .toList();
    }

    private static JsonNode successItems(JsonNode root) throws SmsProviderException {
        JsonNode code = root.get("code");
        if (code == null || !code.isIntegralNumber() || !code.canConvertToInt()
                || code.intValue() != 0) {
            throw invalidResponse();
        }
        JsonNode items = root.get("msg");
        if (items == null || !items.isArray()) {
            throw invalidResponse();
        }
        return items;
    }

    private static long positiveLong(JsonNode node, String field) throws SmsProviderException {
        try {
            long value;
            if (node != null && node.isIntegralNumber() && node.canConvertToLong()) {
                value = node.longValue();
            } else if (node != null && node.isTextual() && node.textValue().matches("[1-9][0-9]{0,18}")) {
                value = Long.parseLong(node.textValue());
            } else {
                throw invalidResponse();
            }
            if (value <= 0) {
                throw invalidResponse();
            }
            return value;
        } catch (NumberFormatException exception) {
            throw invalidResponse();
        }
    }

    private static String flexibleIdentifier(JsonNode node, String field, int maxLength)
            throws SmsProviderException {
        if (node != null && node.isIntegralNumber() && node.canConvertToLong() && node.longValue() >= 0) {
            return Long.toString(node.longValue());
        }
        return text(node, field, maxLength);
    }

    private static String text(JsonNode node, String field, int maxLength) throws SmsProviderException {
        if (node == null || !node.isTextual()) {
            throw invalidResponse();
        }
        String value = node.textValue().strip();
        if (value.isEmpty() || value.length() > maxLength
                || value.chars().anyMatch(Character::isISOControl)) {
            throw invalidResponse();
        }
        return value;
    }

    private static String localizedName(JsonNode item) throws SmsProviderException {
        JsonNode nameZh = item.get("name_zh");
        if (nameZh != null) {
            return text(nameZh, "country.name_zh", 128);
        }
        return text(item.get("name_cn"), "country.name_cn", 128);
    }

    private static BigDecimal money(JsonNode node) throws SmsProviderException {
        try {
            BigDecimal value;
            if (node != null && node.isNumber()) {
                value = node.decimalValue();
            } else if (node != null && node.isTextual()) {
                value = new BigDecimal(node.textValue());
            } else {
                throw invalidResponse();
            }
            BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() < 0 || normalized.precision() - normalized.scale() > 15) {
                throw invalidResponse();
            }
            return normalized;
        } catch (ArithmeticException | NumberFormatException exception) {
            throw invalidResponse();
        }
    }

    private static SmsProviderException invalidResponse() {
        return new SmsProviderException(
                LubanApiClient.PROVIDER_CODE,
                SmsProviderFailureType.INVALID_RESPONSE,
                null);
    }
}
