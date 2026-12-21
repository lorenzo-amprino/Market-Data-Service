# Separate the weekly FIRDS census from canonical admission and Universe growth

Per [decision #46](https://github.com/lorenzo-amprino/Market-Data-Service/issues/46), collect the weekly ESMA FIRDS FULINS category C full across all reported MICs. Exclude daily deltas and other categories. Publish only complete releases for reconciliation. Retain the reported name and full CFI per ISIN and trading MIC, keeping the technical MIC separate. Neither MIC establishes a Listing, trading currency or Primary designation. A missing report cannot remove or retire a canonical identity.

The census job runs asynchronously on Sundays at 06:00 UTC by default. Override `market-data.firds.cron` with a Spring cron expression or `-` to disable. Canonical reads never trigger it.

A complete release can admit a Financial Instrument without a Listing when it establishes the ISIN, name and [classification](0019-classify-instruments-from-coherent-firds-fulls.md). New FIRDS admissions enroll the Financial Instrument for reference-data maintenance. Reconciling an existing instrument preserves its membership.

On-demand acquisition verifies the submitted Provider Identifier independently of Discovery Search. Verified Financial Instrument evidence can yield a canonical instrument without a Listing; creating a Listing also requires evidence identifying the same ISIN, Venue, Listing Symbol, currency, and lifecycle status on the trading line. Acquisition does not infer a Primary Listing, replace conflicting canonical facts, or enroll either subject for maintenance.

## Original policy (superseded for FIRDS coverage)

**Revised by decisions #43 and #46.** The weekly FIRDS category C census and verified on-demand acquisition grow the catalog independently of maintenance. New FIRDS admissions enroll the Financial Instrument for reference data. Outside FIRDS, use the Financial Instrument PUT. Acquisition leaves existing membership unchanged. Only the individual Listing PUT enrolls prices. See [Listing price maintenance](0015a-listing-price-maintenance.md).

## Original decision (superseded)

Market Data Service v1 will not import a global catalog of all investable instruments by default. Instead, the Universe will start from a small configured seed set and grow on demand: explicit Discovery Search may synchronously query Data Providers for candidate instruments or listings, while admin, portfolio-driven, or user-initiated Instrument Discovery Requests trigger acquisition of selected candidates and may add them to the Universe with bounded ingestion and backfill when requested. This keeps a personal-use deployment lightweight and avoids provider load, rate-limit pressure, storage growth, and maintenance work for instruments that no consumer actually needs, while still supporting interactive onboarding of missing instruments.
