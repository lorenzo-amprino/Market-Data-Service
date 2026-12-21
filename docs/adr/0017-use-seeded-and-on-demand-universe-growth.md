# Use seeded and on-demand Universe growth

**Revised by decisions #43 and #46.** The weekly FIRDS category C census and verified on-demand acquisition grow the catalog independently of maintenance. New FIRDS admissions enroll the Financial Instrument for reference data. Outside FIRDS, use the Financial Instrument PUT. Acquisition leaves existing membership unchanged. Only the individual Listing PUT enrolls prices. See [Listing price maintenance](0015a-listing-price-maintenance.md).

## Original decision (superseded)

Market Data Service v1 will not import a global catalog of all investable instruments by default. Instead, the Universe will start from a small configured seed set and grow on demand: explicit Discovery Search may synchronously query Data Providers for candidate instruments or listings, while admin, portfolio-driven, or user-initiated Instrument Discovery Requests trigger acquisition of selected candidates and may add them to the Universe with bounded ingestion and backfill when requested. This keeps a personal-use deployment lightweight and avoids provider load, rate-limit pressure, storage growth, and maintenance work for instruments that no consumer actually needs, while still supporting interactive onboarding of missing instruments.
