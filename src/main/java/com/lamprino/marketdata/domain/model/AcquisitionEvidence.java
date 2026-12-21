package com.lamprino.marketdata.domain.model;

import java.util.Set;

public record AcquisitionEvidence(String identifier, String isin, String name, String instrumentType,
                                  String status, Target target, Line line, String reference) {
    private static final String FIRDS_CLASSIFIED_FUND = "collective_investment_vehicle";
    private static final Set<String> INSTRUMENT_TYPES = Set.of("stock", "etf", "bond", FIRDS_CLASSIFIED_FUND);
    private static final Set<String> INSTRUMENT_STATUSES = Set.of("active", "inactive", "matured", "merged");
    private static final Set<String> LISTING_STATUSES = Set.of("active", "suspended", "delisted");

    public boolean verifies(String requestedIdentifier) {
        return requestedIdentifier.equals(identifier)
                && isin != null && isin.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]")
                && name != null && !name.isBlank()
                && instrumentType != null && INSTRUMENT_TYPES.contains(instrumentType)
                && status != null && INSTRUMENT_STATUSES.contains(status)
                && target != null && reference != null && !reference.isBlank();
    }

    public Line verifiedLine() {
        return line != null && line.isVerifiedFor(isin) ? line : null;
    }

    public boolean requiresExistingClassification() {
        return FIRDS_CLASSIFIED_FUND.equals(instrumentType);
    }

    public enum Target { INSTRUMENT, LISTING }

    public record Line(String isin, String venueCode, String symbol, String currency, String status) {
        private boolean isVerifiedFor(String instrumentIsin) {
            return isin != null && isin.equals(instrumentIsin)
                    && venueCode != null && venueCode.matches("[A-Z0-9]{4}")
                    && symbol != null && !symbol.isBlank() && symbol.equals(symbol.strip())
                    && currency != null && currency.matches("[A-Z]{3}")
                    && status != null && LISTING_STATUSES.contains(status);
        }
    }
}
