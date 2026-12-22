package com.lamprino.marketdata.domain.model;

public final class ListingLookupKey {
    private ListingLookupKey() {}

    public static boolean validVenue(String code) {
        return code != null && code.matches("[A-Z0-9]{4}");
    }

    public static boolean validSymbol(String symbol) {
        return symbol != null && !symbol.isEmpty() && symbol.equals(strip(symbol));
    }

    public static String strip(String text) {
        return text == null ? "" : text.replaceAll("^[\\p{javaWhitespace}\\p{Z}]+|[\\p{javaWhitespace}\\p{Z}]+$", "");
    }
}
