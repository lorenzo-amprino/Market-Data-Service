# Market Data Service API Design

## Purpose

This document describes the v1 internal HTTP API design for Market Data Service. APIs expose canonical Financial Instruments, Listings, daily Observed Prices, Dividends, Corporate Actions, Data Availability, and explicit discovery/acquisition workflows for instruments not yet known locally.

## Design constraints from ADRs

- Canonical API paths use internal UUID resource identifiers.
- Natural identifiers such as ISIN, venue code plus symbol, and provider identifiers are resolved through lookup endpoints.
- Canonical read APIs serve local database data and do not call external Data Providers synchronously.
- Explicit Discovery Search endpoints may call Data Providers synchronously and return best-effort candidates.
- Instrument Discovery Requests verify and acquire canonical identities asynchronously. Maintenance is controlled separately.
- Missing resources return `404`; unavailable data for existing resources returns `200` with explicit Data Availability.
- Consumers must supply a Listing UUID for Latest Price and history. The service never chooses a Listing or aggregates series, even for a single or sole maintained Listing.
- Prices are daily observed prices in the Listing currency.
- FX conversion, realtime quotes, intraday bars, and fixed-income analytics are outside v1.

## Response style

V1 uses direct JSON responses rather than a mandatory global `{ data, meta }` envelope. Endpoint-specific metadata such as pagination, Data Availability, Data Provenance, or retrieval timestamps is included where it adds value.

Collection responses use an explicit `items` array and may include pagination metadata when needed.

Example collection response:

```json
{
  "items": [],
  "page": {
    "limit": 50,
    "next_cursor": null
  }
}
```

## Error response style

V1 uses a simple structured error shape rather than RFC 7807.

```json
{
  "error": {
    "code": "instrument_not_found",
    "message": "Financial Instrument not found",
    "details": {}
  }
}
```

Common error codes include:

- `instrument_not_found`
- `listing_not_found`
- `lookup_ambiguous`
- `invalid_request`
- `discovery_unavailable`
- `provider_rate_limited`

## Pagination and ordering

Generic collection endpoints use cursor pagination with `limit` and `cursor`. The default `limit` is 50 unless an endpoint specifies otherwise.

Time-series endpoints use explicit date ranges with `from` and `to` query parameters and return records ordered by date ascending by default. A `limit` parameter may be added to protect large responses, but date range filtering is the primary control.

Catalog Listing collections sort by `venue_code`, then `symbol`, ascending. `primary` is true only for an explicitly recorded designation from the issuer, Venue or a qualified source with verifiable origin. At most one Listing per Financial Instrument can be marked. Without a recorded designation, every Listing returns `primary: false`.

FIRDS reports do not appear as Listings. The catalog exposes independently attested trading lines, including multiple lines for the same reported ISIN and trading MIC when their Venue and Listing Symbol identify them separately. Conflicting current Primary attestations produce `primary: false` for all Listings of the Financial Instrument. A verified same-line rename updates the Venue/Symbol lookup while preserving the Listing UUID and history; the previous symbol is not a lookup alias.

## Endpoints

### Local instrument search

```http
GET /instruments/search?q={query}&instrument_type={type}&cfi_group={group}&limit={limit}&cursor={cursor}
```

Searches only canonical local database records. This endpoint does not call external Data Providers synchronously. If no local matches are found, the endpoint returns `200` with an empty `items` array.

`q` is required. Optional `instrument_type` (`stock`, `bond`, `etf`, `collective_investment_vehicle`) and `cfi_group` (`CE`, `CI`, `CB`, `CH`, `CS`, `CF`, `CP`, `CM`) each accept one exact value. Invalid or repeated filters return `400`. Apply both filters with `q` before limiting. Group filters exclude nulls. Valid combinations such as `etf` and `CB` return `200` with no matches.

Search, lookup and detail expose `cfi_group: null` without a verified group, including for ETFs acquired outside FIRDS. An instrument can have an empty `listings` array.

Response:

```json
{
  "items": [
    {
      "instrument_id": "uuid",
      "name": "Vanguard FTSE All-World UCITS ETF",
      "instrument_type": "etf",
      "cfi_group": "CE",
      "isin": "IE00BK5BQT80",
      "status": "active",
      "data_availability": "available",
      "listings": [
        {
          "listing_id": "uuid",
          "venue_code": "XETR",
          "symbol": "VWCE",
          "currency": "EUR",
          "status": "active",
          "primary": true
        }
      ]
    }
  ],
  "page": {
    "limit": 50,
    "next_cursor": null
  }
}
```

### Discovery Search

```http
GET /instrument-discovery/search?q={query}&limit={limit}
```

Searches external Data Providers synchronously for best-effort candidate Financial Instruments or Listings that may not be known locally. Results are not canonical Market Data Service records until acquired through an Instrument Discovery Request. The endpoint may be rate-limited, disabled by provider or environment, and may return partial or incomplete results.

Supply a nonblank `q` and optionally `limit` (1–100, default 50 across all sources). Invalid requests return `400 invalid_request`. A successful source yields `200` with `items`, even when empty or another source fails. With no success, a provider rate limit yields `429 provider_rate_limited`; otherwise disabled or temporarily unavailable discovery yields `503 discovery_unavailable`. Errors use the common error envelope above.

`already_known` and the known IDs are indicative only. Search checks provider-scoped identifiers, ISIN and Venue plus Listing Symbol against the local catalog. Conflicting identities or Listing attributes suppress the hint. An ISIN alone never selects a Listing. Discovery neither writes canonical data nor changes Universe membership.

**Qualification gate:** No real channel is qualified or enabled here. Before implementing `QualifiedDiscoveryProvider` on a Data Provider adapter, document permission for automated search and intended result use, repeatable access and measured limits from the target environment, and sample evidence for identifier, Venue, symbol and currency mappings (including ambiguous and incomplete results). Require explicit per-source deployment opt-in via `discoveryEnabled()` with a disabled default. General ingestion enablement is insufficient. Adapters bound network timeouts, normalize candidate fields and signal throttling with `RateLimitedException`. The example below is illustrative only.

Response:

```json
{
  "items": [
    {
      "provider": "yahoo",
      "provider_identifier": "VWCE.DE",
      "name": "Vanguard FTSE All-World UCITS ETF Acc",
      "instrument_type": "etf",
      "isin": "IE00BK5BQT80",
      "venue_code": "XETR",
      "symbol": "VWCE",
      "currency": "EUR",
      "confidence": "high",
      "already_known": false,
      "known_instrument_id": null,
      "known_listing_id": null
    }
  ]
}
```

`isin`, `venue_code`, `symbol`, and `currency` may be null when a provider search result is incomplete. `confidence` is one of `high`, `medium`, or `low`.

### Create Instrument Discovery Request

```http
POST /instrument-discovery-requests
```

Queues verified acquisition for a selected Discovery Search candidate or directly supplied Provider Identifier. Submit the candidate object itself or just its `provider` and `provider_identifier`; the worker uses only these two values and verifies the evidence independently. `add_to_universe` is rejected with `400 invalid_request`. Use the separate Universe membership PUTs for maintenance. Acquisition never changes existing membership or starts a backfill.

Request:

```json
{
  "provider": "yahoo",
  "provider_identifier": "VWCE.DE"
}
```

Response: `202 Accepted`

```json
{
  "request_id": "uuid",
  "status": "pending"
}
```

**Qualification gate:** No real channel is qualified or enabled for acquisition. Before implementing `QualifiedAcquisitionProvider`, document permission for automated retrieval and retention of the verified facts, repeatable access and measured limits, and evidence linking the exact Provider Identifier to the Financial Instrument and, where applicable, the trading line. Require an enabled Data Provider record and explicit `acquisitionEnabled()` opt-in independently of Discovery Search and general ingestion. The adapter supplies a durable evidence reference and bounds its lookup time below the five-minute worker lease. The example uses an illustrative provider code.

### Get Instrument Discovery Request

```http
GET /instrument-discovery-requests/{request_id}
```

Returns `pending`, `running`, `completed`, or `failed`, with `404 request_not_found` for an unknown request ID. `result` is present only on completion. `listing_id` can be null when a Financial Instrument was verified but no Listing could be resolved; a Listing-scoped Provider Identifier is not bound in that case. `completed_at` is set for both terminal states. A failed request has a `failure_reason` of `provider_unavailable`, `unverified_identity`, `identity_conflict`, or `acquisition_failed`. Clients can submit a new request to retry. Consistent verified evidence reuses the existing canonical IDs, including for previously admitted FIRDS funds. Acquisition does not assign or change any FIRDS classification.

Response:

```json
{
  "request_id": "uuid",
  "status": "completed",
  "result": {
    "instrument_id": "uuid",
    "listing_id": "uuid"
  },
  "failure_reason": null,
  "created_at": "2026-06-01T10:00:00Z",
  "completed_at": "2026-06-01T10:01:30Z"
}
```

### Set Financial Instrument Universe membership

```http
PUT /instruments/{instrument_id}/universe-membership
```

Set reference-data maintenance for an existing Financial Instrument, including one acquired outside FIRDS. FIRDS admission enables this membership automatically. Listing membership is independent. Dividend and Corporate Action maintenance is deferred.

Both membership PUTs require a boolean `member`. They return the resulting membership and unchanged Data Availability. `maintenance_data_types` describes the scope controlled by the flag; when false, no automatic work is authorized. Membership changes preserve saved data. Neither PUT returns or creates legacy backfill requests.

Request:

```json
{
  "member": true
}
```

Response:

```json
{
  "instrument_id": "uuid",
  "listing_id": null,
  "universe_member": true,
  "data_availability": "unavailable",
  "data_availability_reason": "provider_unavailable",
  "maintenance_data_types": ["reference_data"]
}
```

### Set Listing Universe membership

```http
PUT /listings/{listing_id}/universe-membership
```

Enable or disable price maintenance for this Listing alone. Each fact requires a qualified source. New Final closes take priority over asynchronous, windowed recovery of missing unadjusted daily OHLCV to the oldest compatible history available. Latest delayed trade refresh runs separately. Unenrollment stops future work and new windows. Reenrollment restores eligibility for missing history. Canonical reads never trigger or expedite jobs.

Request:

```json
{
  "member": true
}
```

Response:

```json
{
  "instrument_id": null,
  "listing_id": "uuid",
  "universe_member": true,
  "data_availability": "available",
  "data_availability_reason": null,
  "maintenance_data_types": ["final_daily_ohlcv", "latest_delayed_trade"]
}
```

### Exact instrument lookup

```http
GET /instruments/lookup?isin={isin}
GET /instruments/lookup?venue_code={venue_code}&symbol={symbol}
GET /instruments/lookup?provider={provider}&provider_identifier={provider_identifier}
```

Resolves exact natural or provider-specific identifiers against canonical local database records. This endpoint does not call external Data Providers synchronously.

Response:

```json
{
  "instrument_id": "uuid",
  "matched_by": "venue_symbol",
  "instrument": {
    "instrument_id": "uuid",
    "name": "Enel Spa",
    "instrument_type": "stock",
    "cfi_group": null,
    "isin": "IT0003128367",
    "status": "active",
    "data_availability": "available"
  },
  "listing": {
    "listing_id": "uuid",
    "venue_code": "XMIL",
    "symbol": "ENEL",
    "currency": "EUR",
    "status": "active",
    "primary": true
  }
}
```

For `isin` lookup, `listing` is `null`. For `venue_code + symbol` lookup, `listing` is the matched Listing. For `provider + provider_identifier` lookup, `listing` is populated only when the provider identifier maps to a Listing.

Ambiguous lookup returns `409 Conflict` with `lookup_ambiguous`. Lookup miss returns `404` because no canonical local resource matches the exact identifier.

### Get Financial Instrument detail

```http
GET /instruments/{instrument_id}
```

Returns canonical Financial Instrument details and instrument-type-specific metadata. Listings are not embedded; use the listings endpoint to retrieve them.

ETF and Bond Metadata with a recorded retrieval time are usable through seven elapsed days. Older metadata yields `stale` / `stale_metadata` with `metadata: null`; canonical identity remains visible. Without retrieval provenance the stored availability applies. Membership changes, Dividend and Corporate Action timestamps are excluded from this calculation.

Response:

```json
{
  "instrument_id": "uuid",
  "name": "Vanguard FTSE All-World UCITS ETF",
  "instrument_type": "etf",
  "cfi_group": "CE",
  "isin": "IE00BK5BQT80",
  "issuer": null,
  "issuer_country": null,
  "status": "active",
  "data_availability": "available",
  "data_availability_reason": null,
  "metadata": {
    "fund_manager": "Vanguard",
    "domicile_country": "IE",
    "ter": 0.22,
    "replication": "physical",
    "distribution_policy": "accumulating",
    "benchmark": "FTSE All-World",
    "index_provider": "FTSE Russell"
  }
}
```

`metadata` is polymorphic by `instrument_type`; unavailable metadata fields may be null. ETFs retain ETF metadata regardless of group. `collective_investment_vehicle` returns `metadata: {}`. Missing instrument returns `404` with `instrument_not_found`.

### List Financial Instrument Listings

```http
GET /instruments/{instrument_id}/listings
```

Returns Listings for a Financial Instrument. The response is not paginated in v1 because a single instrument is expected to have a small number of Listings.

Response:

```json
{
  "instrument_id": "uuid",
  "items": [
    {
      "listing_id": "uuid",
      "venue": {
        "venue_code": "XETR",
        "name": "Xetra",
        "country": "DE",
        "timezone": "Europe/Berlin",
        "calendar_code": "XETR"
      },
      "symbol": "VWCE",
      "currency": "EUR",
      "status": "active",
      "primary": true,
      "data_availability": "available",
      "data_availability_reason": null
    }
  ]
}
```

Missing instrument returns `404` with `instrument_not_found`.

### Get current prices

```http
GET /listings/{listingId}/prices/current
GET /instruments/{instrumentId}/prices/current?listing_id={listingId}
```

The Listing route returns one result. The Financial Instrument route returns an unpaged `{ "items": [...] }` ordered by `venue_code`, `symbol`, then `listing_id`. Omit `listing_id` to get all canonical Listings, including ones without usable data. A filter must identify a Listing of the requested Financial Instrument and keeps the collection shape. A known Financial Instrument without Listings returns `200` with empty `items`. An unknown Financial Instrument, an unknown Listing, or a filter belonging to another Financial Instrument returns `404`.

Each result identifies the Listing and its trading currency and has two independent blocks:

```json
{
  "instrument_id": "11111111-1111-1111-1111-111111111111",
  "listing_id": "22222222-2222-2222-2222-222222222222",
  "venue_code": "XETR",
  "symbol": "VWCE",
  "currency": "EUR",
  "delayed_trade": {
    "data_availability": "unavailable",
    "data_availability_reason": "not_maintained",
    "price": null,
    "session_date": null,
    "data_provider": null,
    "retrieved_at": null,
    "executed_at": null
  },
  "final_close": {
    "data_availability": "available",
    "data_availability_reason": null,
    "price": 8.18,
    "session_date": "2026-06-01",
    "data_provider": "example",
    "retrieved_at": "2026-06-01T18:10:00Z"
  }
}
```

Session dates come from the Listing's Market Calendar; timestamps are offset-bearing ISO 8601. The latest valid Delayed Trade is selected by execution time from the most recent session that has opened. It stays current across closures and holidays. At the next opening, the previous session's executions stop qualifying. Cancelling an execution exposes the next-most-recent valid execution for that session, if any; a correction replaces the original execution's values.

Final close uses the latest eligible unadjusted Final daily bar for a completed session. An earlier close stays available until the next publication deadline, then becomes `stale` with null price unless a newer Final is present. Provisional observations, adjusted history, other Listings and the other current-price block never fill a gap.

Known Listings always return both blocks. If a usable value exists, a failed refresh does not hide it. Otherwise `data_availability_reason` is `market_calendar_unavailable` when the required session cannot be verified, `not_maintained` when the fact is not maintained, `provider_unavailable` after a recorded ingestion failure, `no_trade_observed_for_session` when no valid execution was observed for that session, or `no_final_price` when the required Final is absent. `no_trade_observed_for_session` does not mean that no trading occurred. See the [current-price resolution](https://github.com/lorenzo-amprino/Market-Data-Service/issues/53#issuecomment-7891458008) and [ADR 0014](adr/0014-use-market-calendars-for-price-freshness.md).

### Get latest Listing price

```http
GET /listings/{listing_id}/prices/latest?status={status}
```

Returns the freshest available daily Observed Price for a Listing. By default, the endpoint may return a provisional or final price. If `status=final`, it returns the latest final price only.

The Listing's Venue calendar determines freshness ([ADR 0014](adr/0014-use-market-calendars-for-price-freshness.md)). A new session starts at its opening instant. A previous Final remains usable through closures and the publication delay. At the deadline the older observation becomes `stale` with null price and OHLCV. When calendar coverage cannot establish freshness, the result is `unavailable` with `market_calendar_unavailable`. These responses use HTTP `200` and leave saved history intact. Enrollment and failed refreshes do not invalidate usable observations.

Available response:

```json
{
  "listing_id": "uuid",
  "instrument_id": "uuid",
  "date": "2026-06-01",
  "price": 8.18,
  "price_kind": "close",
  "open": 8.10,
  "high": 8.20,
  "low": 8.05,
  "close": 8.18,
  "adjusted_close": 8.12,
  "volume": 1200000,
  "currency": "EUR",
  "status": "final",
  "data_availability": "available",
  "data_availability_reason": null,
  "data_provider": "yahoo",
  "retrieved_at": "2026-06-01T18:10:00Z"
}
```

Unavailable-data response for an existing Listing:

```json
{
  "listing_id": "uuid",
  "instrument_id": "uuid",
  "price": null,
  "data_availability": "unavailable",
  "data_availability_reason": "no_price_history"
}
```

`price` is always the unadjusted close. `adjusted_close` is optional and does not replace the unadjusted Observed Price. Missing Listing returns `404` with `listing_not_found`.

### Get Listing price history

```http
GET /listings/{listing_id}/prices?from={date}&to={date}&interval=daily
```

Returns daily Observed Prices for a Listing ordered by date ascending. `from` and `to` are required and inclusive. The optional `interval` accepts `daily`.

Response:

```json
{
  "listing_id": "uuid",
  "instrument_id": "uuid",
  "currency": "EUR",
  "data_availability": "available",
  "data_availability_reason": null,
  "items": [
    {
      "date": "2026-06-01",
      "open": 8.10,
      "high": 8.20,
      "low": 8.05,
      "close": 8.18,
      "adjusted_close": 8.12,
      "volume": 1200000,
      "status": "final",
      "data_provider": "yahoo",
      "retrieved_at": "2026-06-01T18:10:00Z"
    }
  ]
}
```

If the Listing exists but no prices are available for the requested range, the endpoint returns `200` with an empty `items` array and explicit Data Availability. Missing Listing returns `404` with `listing_not_found`.

### Get Adjusted Daily History

```http
GET /listings/{listing_id}/prices/adjusted?from=2026-06-01&to=2026-06-03
```

Both dates are required, inclusive Venue session dates. Only `interval=daily` is supported (default). Reversed ranges and unsupported intervals return `400`. A missing Listing returns `404 listing_not_found`. A known Listing with no adjusted rows in range returns `200`, `items: []`, `data_availability: unavailable` and `data_availability_reason: no_adjusted_price_history`.

Example with a synthetic source. Supported OHLC bases are `splits`, `distributions` and `splits_and_distributions`. Volume can use any of these conventions or `unadjusted`.

```json
{
  "listing_id": "22222222-2222-2222-2222-222222222222",
  "instrument_id": "11111111-1111-1111-1111-111111111111",
  "currency": "EUR",
  "data_availability": "available",
  "data_availability_reason": null,
  "items": [{
    "date": "2026-06-03",
    "open": 4.10, "high": 4.20, "low": 4.00, "close": 4.15,
    "volume": 240,
    "ohlc_adjustment_basis": "splits",
    "volume_treatment": "unadjusted",
    "methodology": "Backward split adjustment",
    "venue_differences": "Excludes closing auction",
    "data_provider": "fixture",
    "retrieved_at": "2026-06-04T00:10:00Z"
  }]
}
```

Items are ordered by date ascending. Availability indicates at least one bar in range; gaps remain gaps. Volume treatment is independent of OHLC adjustment. `venue_differences` records known differences; null makes no claim of official Venue equivalence. Neither series supplies missing dates for the other. The optional `adjusted_close` on Observed Prices remains independent. Latest Price and Final close never use this series.

### Get Financial Instrument dividends

```http
GET /instruments/{instrument_id}/dividends?from={date}&to={date}&limit={limit}
```

Returns cash Dividends associated with a Financial Instrument. `from` and `to` are optional; when omitted, v1 may return all locally stored dividends up to the configured response limit. Results are ordered by `ex_date` ascending when a range is supplied.

Response:

```json
{
  "instrument_id": "uuid",
  "currency_policy": "native",
  "data_availability": "available",
  "data_availability_reason": null,
  "items": [
    {
      "ex_date": "2026-05-15",
      "payment_date": "2026-05-22",
      "amount": 0.43,
      "currency": "EUR",
      "data_provider": "yahoo",
      "retrieved_at": "2026-05-16T08:00:00Z"
    }
  ]
}
```

Dividends are returned in their native currency. Missing instrument returns `404` with `instrument_not_found`.

### Get Financial Instrument corporate actions

```http
GET /instruments/{instrument_id}/corporate-actions?from={date}&to={date}&limit={limit}
```

Returns v1 Corporate Actions associated with a Financial Instrument: splits, reverse splits, and mergers. Results are ordered by `effective_date` ascending when a range is supplied. Corporate Actions are Financial Instrument facts and include Data Provenance.

Response:

```json
{
  "instrument_id": "uuid",
  "data_availability": "available",
  "data_availability_reason": null,
  "items": [
    {
      "action_type": "split",
      "effective_date": "2026-06-01",
      "ratio_numerator": 2,
      "ratio_denominator": 1,
      "target_instrument_id": null,
      "description": "2-for-1 split",
      "data_provider": "yahoo",
      "retrieved_at": "2026-06-02T08:00:00Z"
    }
  ]
}
```

Missing instrument returns `404` with `instrument_not_found`.

### Get Data Availability

```http
GET /instruments/{instrument_id}/data-availability
GET /listings/{listing_id}/data-availability
```

Returns granular Data Availability for a known Financial Instrument or Listing. This endpoint is useful when consumers need to explain stale or unavailable data by category.

Response:

```json
{
  "subject_type": "financial_instrument",
  "subject_id": "uuid",
  "items": [
    {
      "data_type": "metadata",
      "status": "available",
      "reason": null,
      "checked_at": "2026-06-01T08:00:00Z"
    },
    {
      "data_type": "latest_price",
      "status": "stale",
      "reason": "older_than_expected_market_day",
      "checked_at": "2026-06-01T08:00:00Z"
    }
  ]
}
```

Missing subject returns `404` with `instrument_not_found` or `listing_not_found`.

## Status code summary

- `200 OK`: successful synchronous read, including empty search results or unavailable data for an existing resource.
- `202 Accepted`: asynchronous Instrument Discovery Request created.
- `400 Bad Request`: invalid query parameters or malformed request body.
- `404 Not Found`: addressed resource (including an Instrument Discovery Request) or exact lookup target does not exist locally.
- `409 Conflict`: exact lookup is ambiguous.
- `429 Too Many Requests`: Discovery Search is rate-limited.
- `503 Service Unavailable`: Discovery Search is disabled or provider discovery is temporarily unavailable.

## V1 exclusions

The v1 API does not expose FX conversion, realtime quotes, intraday bars, adjusted OHLCV calculated by the service, bond analytics, or direct provider pass-through data as canonical market data.
