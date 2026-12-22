package com.lamprino.marketdata.domain.firds;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import com.lamprino.marketdata.domain.model.ListingLookupKey;

/** Normalized attestations supplied only by qualified reference adapters. */
public final class FirdsListingEvidence {
    private FirdsListingEvidence() {}

    public record Batch(List<Line> lines, List<Lifecycle> lifecycle, List<Primary> primary) {
        public Batch {
            lines = List.copyOf(lines);
            lifecycle = List.copyOf(lifecycle);
            primary = List.copyOf(primary);
        }
    }

    public record Proof(String source, String reference, Instant retrievedAt, LocalDate effectiveDate) {
        public Proof {
            if (blank(source) || blank(reference) || retrievedAt == null) {
                throw new IllegalArgumentException("Evidence requires source, reference and retrieval time");
            }
        }
    }

    public record Venue(String code, String name, String timezone, String calendar) {
        public boolean complete() {
            if (!ListingLookupKey.validVenue(code) || blank(name) || blank(timezone) || blank(calendar)) {
                return false;
            }
            try {
                return !(ZoneId.of(timezone) instanceof ZoneOffset);
            } catch (DateTimeException e) {
                return false;
            }
        }
    }

    public enum LineChange { SNAPSHOT, RENAME, CORRECTION }

    /** lineKey identifies the same venue-attested line across sources and through a rename. */
    public record Line(String isin, String tradingMic, Venue venue, String lineKey, String symbol,
            String currency, String status, String aliasReference, LineChange change, Proof proof) {
        public boolean complete() {
            return !blank(isin) && ListingLookupKey.validVenue(tradingMic) && venue != null && venue.complete()
                    && !blank(lineKey) && ListingLookupKey.validSymbol(symbol)
                    && currency != null && currency.matches("[A-Z]{3}")
                    && isStatus(status) && change != null
                    && (change == LineChange.SNAPSHOT || proof.effectiveDate() != null)
                    && (tradingMic.equals(venue.code()) || (!blank(aliasReference)
                            && !("ETFP".equals(tradingMic) && "XMIL".equals(venue.code()))
                            && !("XMIL".equals(tradingMic) && "ETFP".equals(venue.code()))));
        }
    }

    public record Lifecycle(String isin, String lineKey, String status, Proof proof) {}

    /** One authority can designate, replace or explicitly revoke its own designation (null lineKey). */
    public record Primary(String isin, String authority, String lineKey, Proof proof) {}

    public static boolean isStatus(String status) {
        return "active".equals(status) || "suspended".equals(status) || "delisted".equals(status);
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
