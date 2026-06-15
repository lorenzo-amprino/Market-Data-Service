# Select Preferred Listings from canonical Listing reference data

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
