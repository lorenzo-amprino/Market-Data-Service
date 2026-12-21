# Require explicit Listing selection for Latest Price and history

The decisions in [#56](https://github.com/lorenzo-amprino/Market-Data-Service/issues/56) and [#57](https://github.com/lorenzo-amprino/Market-Data-Service/issues/57) supersede the selection policy below before v1 release.

Consumers choose a Listing from the local catalog and supply its UUID for Latest Price and history. The service never selects a Listing or combines series, even for a singleton, the only maintained Listing or a Primary Listing. ADR 0016 continues to apply to the Listing routes.

The Financial Instrument current-price route returns a collection of separate Listing results. An optional Listing UUID filters that collection without changing its shape; Primary Listing designation has no effect ([decision #53](https://github.com/lorenzo-amprino/Market-Data-Service/issues/53#issuecomment-7891458008)).

`primary` reports an explicit designation for that line by the issuer, Venue or a qualified source with verifiable origin. Record at most one per Financial Instrument. Conflicting current attestations leave all Listings unmarked pending resolution. Neither FIRDS MIC, admission request, Venue priority, uniqueness, trading activity nor prices establish a designation. The marker has no effect on ordering.

FIRDS reconciliation retains the source and originating authority, reference, retrieval time and documented effective date of each Primary attestation. A documented replacement supersedes the same authority's previous designation; an effective revocation withdraws it. Another authority's designation remains current until it is replaced or revoked by that authority. Evidence is retained through conflicts and neither a missing report nor a new Listing is a revocation.

## Superseded: Select Preferred Listings from canonical Listing reference data

Market Data Service will derive a Financial Instrument's Preferred Listing from canonical Listing reference data, not from Data Provider ordering, price freshness, liquidity, or temporary provider support. The same policy applies to Financial Instrument-level Latest Price and historical Observed Price endpoints in v1.

A Listing is usable for Preferred Listing selection only when it is active and has the reference data needed to interpret Listing prices: Venue, Listing Symbol, Currency, and Market Calendar information.

Selection is deterministic:

1. If exactly one active usable Listing is explicitly marked as the Primary Listing for the Financial Instrument, select it as the Preferred Listing.
2. If exactly one active usable Listing exists and no active usable Listing is marked as the Primary Listing, select that Listing as the Preferred Listing.
3. If multiple active usable Listings exist and none is marked as the Primary Listing, do not infer a Preferred Listing; return Data Availability `unavailable` with reason `no_preferred_listing`.
4. If more than one active usable Listing is marked as the Primary Listing, do not choose by tie-break; return Data Availability `unavailable` with reason `ambiguous_preferred_listing`.
5. If a Primary Listing marker exists but the marked Listing is inactive or lacks required reference data, do not silently fall back to another Listing; return Data Availability `unavailable` with reason `primary_listing_unusable`.
6. If no active Listings exist for the Financial Instrument, return Data Availability `unavailable` with reason `no_active_listing`.
7. If active Listings exist but none is usable because required reference data is missing, return Data Availability `unavailable` with reason `preferred_listing_unusable`.

The Primary Listing marker is an explicit persisted Listing/reference-data fact. It is not inferred dynamically from provider identifiers, venue priority, observed trading activity, price recency, or insertion order. Preferred Listing remains a derived decision at read time; v1 does not store a separate `preferred_listing_id` on the Financial Instrument.
