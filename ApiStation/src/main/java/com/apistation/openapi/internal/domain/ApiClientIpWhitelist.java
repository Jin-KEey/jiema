package com.apistation.openapi.internal.domain;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ApiClientIpWhitelist {

    public static final int MAX_ENTRIES = 64;

    private final List<IpNetwork> networks;
    private final List<String> entries;

    private ApiClientIpWhitelist(List<IpNetwork> networks) {
        this.networks = List.copyOf(networks);
        this.entries = networks.stream().map(IpNetwork::canonical).toList();
    }

    public static ApiClientIpWhitelist allowAll() {
        return new ApiClientIpWhitelist(List.of());
    }

    public static ApiClientIpWhitelist of(Collection<String> values) {
        Objects.requireNonNull(values, "values must not be null");
        if (values.size() > MAX_ENTRIES) {
            throw invalid();
        }
        Map<String, IpNetwork> unique = new LinkedHashMap<>();
        for (String value : values) {
            IpNetwork network = IpNetwork.parse(value, true);
            unique.putIfAbsent(network.canonical(), network);
        }
        List<IpNetwork> normalized = new ArrayList<>(unique.values());
        normalized.sort(Comparator.comparingInt(IpNetwork::addressLength)
                .thenComparing(IpNetwork::canonical));
        return new ApiClientIpWhitelist(normalized);
    }

    public List<String> entries() {
        return entries;
    }

    public boolean allows(String remoteAddress) {
        if (networks.isEmpty()) {
            return true;
        }
        IpNetwork candidate;
        try {
            candidate = IpNetwork.parse(remoteAddress, false);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        for (IpNetwork network : networks) {
            if (network.contains(candidate.address())) {
                return true;
            }
        }
        return false;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("API client IP whitelist is invalid");
    }

    private record IpNetwork(byte[] address, int prefixLength, String canonical) {

        private IpNetwork {
            address = address.clone();
        }

        static IpNetwork parse(String input, boolean allowCidr) {
            if (input == null || input.isBlank()) {
                throw invalid();
            }
            String value = input.strip();
            if (!value.equals(input) || value.length() > 64) {
                throw invalid();
            }
            int slash = value.indexOf('/');
            if ((!allowCidr && slash >= 0) || slash != value.lastIndexOf('/')) {
                throw invalid();
            }
            String addressText = slash < 0 ? value : value.substring(0, slash);
            byte[] address = parseAddress(addressText);
            int bitLength = address.length * Byte.SIZE;
            int prefix = slash < 0
                    ? bitLength
                    : parsePrefix(value.substring(slash + 1), bitLength);
            if (prefix == 0 || hasHostBits(address, prefix)) {
                throw invalid();
            }
            String normalizedAddress = address.length == 4
                    ? formatIpv4(address)
                    : formatIpv6(address);
            String canonical = prefix == bitLength
                    ? normalizedAddress
                    : normalizedAddress + "/" + prefix;
            return new IpNetwork(address, prefix, canonical);
        }

        int addressLength() {
            return address.length;
        }

        @Override
        public byte[] address() {
            return address.clone();
        }

        boolean contains(byte[] candidate) {
            if (candidate.length != address.length) {
                return false;
            }
            int wholeBytes = prefixLength / Byte.SIZE;
            int remainingBits = prefixLength % Byte.SIZE;
            for (int index = 0; index < wholeBytes; index++) {
                if (address[index] != candidate[index]) {
                    return false;
                }
            }
            if (remainingBits == 0) {
                return true;
            }
            int mask = 0xff << (Byte.SIZE - remainingBits);
            return (address[wholeBytes] & mask) == (candidate[wholeBytes] & mask);
        }

        private static byte[] parseAddress(String value) {
            if (value.indexOf(':') >= 0) {
                return parseIpv6(value);
            }
            return parseIpv4(value);
        }

        private static byte[] parseIpv4(String value) {
            String[] parts = value.split("\\.", -1);
            if (parts.length != 4) {
                throw invalid();
            }
            byte[] result = new byte[4];
            for (int index = 0; index < parts.length; index++) {
                String part = parts[index];
                if (part.isEmpty() || part.length() > 3
                        || (part.length() > 1 && part.charAt(0) == '0')
                        || !part.chars().allMatch(Character::isDigit)) {
                    throw invalid();
                }
                int octet;
                try {
                    octet = Integer.parseInt(part);
                } catch (NumberFormatException exception) {
                    throw invalid();
                }
                if (octet > 255) {
                    throw invalid();
                }
                result[index] = (byte) octet;
            }
            return result;
        }

        private static byte[] parseIpv6(String value) {
            if (value.indexOf('.') >= 0 || value.indexOf('%') >= 0
                    || !value.matches("[0-9A-Fa-f:]+")) {
                throw invalid();
            }
            try {
                InetAddress parsed = InetAddress.getByName(value);
                if (!(parsed instanceof Inet6Address)) {
                    throw invalid();
                }
                byte[] bytes = parsed.getAddress();
                if (isIpv4Mapped(bytes)) {
                    throw invalid();
                }
                return bytes;
            } catch (UnknownHostException exception) {
                throw invalid();
            }
        }

        private static boolean isIpv4Mapped(byte[] address) {
            if (address.length != 16) {
                return false;
            }
            for (int index = 0; index < 10; index++) {
                if (address[index] != 0) {
                    return false;
                }
            }
            return address[10] == (byte) 0xff && address[11] == (byte) 0xff;
        }

        private static int parsePrefix(String value, int maximum) {
            if (value.isEmpty() || value.length() > 3
                    || (value.length() > 1 && value.charAt(0) == '0')
                    || !value.chars().allMatch(Character::isDigit)) {
                throw invalid();
            }
            int prefix;
            try {
                prefix = Integer.parseInt(value);
            } catch (NumberFormatException exception) {
                throw invalid();
            }
            if (prefix < 0 || prefix > maximum) {
                throw invalid();
            }
            return prefix;
        }

        private static boolean hasHostBits(byte[] address, int prefix) {
            int wholeBytes = prefix / Byte.SIZE;
            int remainingBits = prefix % Byte.SIZE;
            if (remainingBits != 0) {
                int hostMask = 0xff >>> remainingBits;
                if ((address[wholeBytes] & hostMask) != 0) {
                    return true;
                }
                wholeBytes++;
            }
            for (int index = wholeBytes; index < address.length; index++) {
                if (address[index] != 0) {
                    return true;
                }
            }
            return false;
        }

        private static String formatIpv4(byte[] address) {
            return (address[0] & 0xff) + "."
                    + (address[1] & 0xff) + "."
                    + (address[2] & 0xff) + "."
                    + (address[3] & 0xff);
        }

        private static String formatIpv6(byte[] address) {
            StringBuilder result = new StringBuilder(39);
            for (int index = 0; index < address.length; index += 2) {
                if (index > 0) {
                    result.append(':');
                }
                int group = (address[index] & 0xff) << 8 | address[index + 1] & 0xff;
                result.append(Integer.toHexString(group));
            }
            return result.toString();
        }
    }
}
