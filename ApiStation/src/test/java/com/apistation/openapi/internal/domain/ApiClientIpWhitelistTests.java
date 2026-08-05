package com.apistation.openapi.internal.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiClientIpWhitelistTests {

    @Test
    void emptyWhitelistAllowsAllAndEntriesAreCanonicalSortedAndUnique() {
        assertTrue(ApiClientIpWhitelist.allowAll().allows("203.0.113.7"));
        assertTrue(ApiClientIpWhitelist.allowAll().allows("2001:db8::7"));

        ApiClientIpWhitelist whitelist = ApiClientIpWhitelist.of(List.of(
                "2001:DB8::1",
                "203.0.113.10",
                "203.0.113.10/32",
                "203.0.113.0/24",
                "2001:db8:0:0:0:0:0:1",
                "2001:db8::1/128"));

        assertEquals(List.of(
                "203.0.113.0/24",
                "203.0.113.10",
                "2001:db8:0:0:0:0:0:1"), whitelist.entries());
    }

    @Test
    void individualAddressesAndCidrBoundariesAreMatchedByAddressFamily() {
        ApiClientIpWhitelist whitelist = ApiClientIpWhitelist.of(List.of(
                "203.0.113.0/24",
                "198.51.100.9",
                "2001:db8:abcd:12::/64"));

        assertTrue(whitelist.allows("203.0.113.0"));
        assertTrue(whitelist.allows("203.0.113.255"));
        assertFalse(whitelist.allows("203.0.114.0"));
        assertTrue(whitelist.allows("198.51.100.9"));
        assertFalse(whitelist.allows("198.51.100.10"));
        assertTrue(whitelist.allows("2001:db8:abcd:12::ffff"));
        assertFalse(whitelist.allows("2001:db8:abcd:13::1"));
        assertFalse(whitelist.allows("not-an-address"));
    }

    @Test
    void rejectsAmbiguousInvalidAndAllNetworkEntries() {
        List<String> invalid = List.of(
                "203.0.113.1/24",
                "0.0.0.0/0",
                "::/0",
                "203.0.113.7/024",
                "203.0.113.007",
                "example.com",
                "::ffff:c000:201",
                "fe80::1%eth0",
                "2001:db8::1/64",
                "203.0.113.1/33",
                "203.0.113.1/24/25",
                " 203.0.113.1",
                "");

        for (String value : invalid) {
            assertThrows(IllegalArgumentException.class,
                    () -> ApiClientIpWhitelist.of(List.of(value)), value);
        }
        assertThrows(NullPointerException.class, () -> ApiClientIpWhitelist.of(null));
        List<String> containsNull = new ArrayList<>();
        containsNull.add("203.0.113.1");
        containsNull.add(null);
        assertThrows(IllegalArgumentException.class,
                () -> ApiClientIpWhitelist.of(containsNull));
    }

    @Test
    void enforcesMaximumBeforeDuplicateRemoval() {
        List<String> maximum = new ArrayList<>();
        for (int index = 0; index < ApiClientIpWhitelist.MAX_ENTRIES; index++) {
            maximum.add("198.51.100." + index);
        }
        assertEquals(ApiClientIpWhitelist.MAX_ENTRIES,
                ApiClientIpWhitelist.of(maximum).entries().size());

        List<String> entries = new ArrayList<>();
        for (int index = 0; index <= ApiClientIpWhitelist.MAX_ENTRIES; index++) {
            entries.add("203.0.113.1");
        }
        assertThrows(IllegalArgumentException.class, () -> ApiClientIpWhitelist.of(entries));
    }
}
