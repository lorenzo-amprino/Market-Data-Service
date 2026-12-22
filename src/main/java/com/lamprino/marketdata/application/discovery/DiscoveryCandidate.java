package com.lamprino.marketdata.application.discovery;

import java.util.Locale;
import java.util.Set;

public record DiscoveryCandidate(
        String providerIdentifier, String name, String instrumentType, String isin,
        String venueCode, String symbol, String currency, String confidence) {

    public DiscoveryCandidate {
        providerIdentifier = required(providerIdentifier);
        name = required(name);
        instrumentType = required(instrumentType).toLowerCase(Locale.ROOT);
        isin = upper(isin);
        venueCode = upper(venueCode);
        symbol = optional(symbol);
        currency = upper(currency);
        confidence = required(confidence).toLowerCase(Locale.ROOT);
        if (!Set.of("high", "medium", "low").contains(confidence)) {
            throw new IllegalArgumentException("Invalid discovery confidence");
        }
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required candidate field");
        }
        return value.strip();
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String upper(String value) {
        String text = optional(value);
        return text == null ? null : text.toUpperCase(Locale.ROOT);
    }
}
