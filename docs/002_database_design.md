# Market Data Service Database Design

## Purpose

This document describes the v1 PostgreSQL schema design for Market Data Service. PostgreSQL is the source of truth for canonical Financial Instruments, Listings, market reference data, daily Observed Prices, provider provenance, Universe membership, and discovery/acquisition state.

## Design constraints from ADRs

- PostgreSQL is the primary market data store.
- Financial Instruments and Listings are separate concepts.
- Canonical API resources use internal UUIDs.
- Canonical read APIs serve local database data.
- Discovery Search candidates are not canonical records until acquired.
- Daily Observed Prices are stored per Listing.
- FX conversion and fixed-income analytics are outside v1.
- Ingestion consistency is per Financial Instrument aggregate or Listing price series aggregate.
- Universe membership is distinct from Data Availability.
- A normalized fact has one winning Data Provider.
- Financial Instrument `universe_member` governs reference data. Listing `universe_member` independently enables qualified price maintenance. V9 indexes enrolled Listing IDs (`listing_enrolled_id_idx`); jobs recheck membership before opening each window.

## FIRDS census (V8)

`firds_full` identifies a weekly ESMA FIRDS category C full by release date. It records the provider, ordered archive URLs and UTC retrieval timestamp upon completion. `firds_report` references that release and preserves each report by ordinal, including repeated or conflicting evidence for an ISIN and trading MIC. The reported name, full CFI and technical MIC remain separate fields.

V19 checkpoints the ordered manifest, complete parts and normalized reports in `firds_full_import`, `firds_full_import_part` and `firds_full_import_report`. A failed part rolls back independently and is retried without downloading any completed part again. A changed manifest for a partially staged release is rejected. Publication moves the complete reports into the census, reconciles classification and clears that release's staging in one transaction. Readers select the newest published release by date; partial releases are never readable through the census.

## Identifier strategy

The schema uses a mixed identifier strategy:

- Canonical entities and facts use UUID primary keys, especially when they are exposed as API resources or represent lifecycle-bearing records.
- Stable reference tables use natural code primary keys when the code is the domain identity.

Examples:

- `financial_instrument.id uuid primary key`
- `listing.id uuid primary key`
- `dividend.id uuid primary key`
- `corporate_action.id uuid primary key`
- `instrument_discovery_request.id uuid primary key`
- `venue.venue_code text primary key`
- `currency.code text primary key`, if a currency table is introduced
- `data_provider.code text primary key`, if a data provider table is introduced

## Core tables

### `financial_instrument`

Stores canonical Financial Instrument identity, common issuer information when applicable, lifecycle state, Data Availability, and Universe membership for instrument-level ingestion.

```sql
create table financial_instrument (
  id uuid primary key,
  instrument_type text not null,
  cfi_group text null,
  classification_release date null references firds_full (release_date),
  name text not null,
  isin text null,
  issuer text null,
  issuer_country text null,
  status text not null,
  data_availability text not null,
  data_availability_reason text null,
  universe_member boolean not null default false,
  sync_enabled boolean not null default true,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint financial_instrument_classification_check check (
    (instrument_type in ('stock', 'bond') and cfi_group is null)
    or (instrument_type = 'etf' and (cfi_group is null or cfi_group = 'CE'))
    or (instrument_type = 'collective_investment_vehicle' and cfi_group is not null
        and cfi_group in ('CI', 'CB', 'CH', 'CS', 'CF', 'CP', 'CM'))
  ),
  constraint financial_instrument_status_check
    check (status in ('active', 'inactive', 'matured', 'merged')),
  constraint financial_instrument_data_availability_check
    check (data_availability in ('available', 'stale', 'unavailable'))
);

create unique index financial_instrument_isin_unique
  on financial_instrument (isin)
  where isin is not null;
```

Instrument-type-specific metadata lives in separate tables, not in `financial_instrument`. `issuer` and `issuer_country` are nullable and apply primarily to stock and bond instruments; ETF manager, domicile country, and index provider live in `etf_metadata`.

V13 adds `cfi_group` and `classification_release`, which links the verified classification to its weekly FIRDS full. Full CFI remains in `firds_report`. A later coherent release updates classification and provenance together for enrolled instruments. Older, conflicting or indeterminate releases leave the verified classification in place. Existing metadata and explicitly selected membership are preserved.

V20 records the source, verified Provider Identifier, reference and retrieval time of qualified name and status refresh for enrolled instruments outside FIRDS in `instrument_reference_provenance`. The source must have a unique existing identity binding and be separately enabled for reference refresh. No provider is currently enabled.

### `venue`

Stores trading venues used by Listings. `venue_code` is the stable venue identity used by the domain, such as `XMIL` or `XETR`.

```sql
create table venue (
  venue_code text primary key,
  name text not null,
  country text null,
  timezone text not null,
  calendar_code text not null,
  created_at timestamptz not null,
  updated_at timestamptz not null
);
```

`calendar_code` may match `venue_code`, but remains separate so multiple venues can share a Market Calendar or a venue can use a specialized calendar mapping.

### `listing`

Stores venue-specific occurrences of Financial Instruments. Listing symbols are unique only within a Venue.

```sql
create table listing (
  id uuid primary key,
  financial_instrument_id uuid not null references financial_instrument (id),
  venue_code text not null references venue (venue_code),
  symbol text not null,
  currency_code text not null,
  status text not null,
  preferred boolean not null default false,
  data_availability text not null,
  data_availability_reason text null,
  universe_member boolean not null default false,
  sync_enabled boolean not null default true,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint listing_status_check
    check (status in ('active', 'suspended', 'delisted')),
  constraint listing_data_availability_check
    check (data_availability in ('available', 'stale', 'unavailable')),
  constraint listing_venue_symbol_unique
    unique (venue_code, symbol)
);

create unique index listing_one_preferred_per_instrument
  on listing (financial_instrument_id)
  where preferred = true;

create index listing_financial_instrument_id_idx
  on listing (financial_instrument_id);
```

V18 stores one qualified Primary Listing designation per Financial Instrument in `attested_primary_listing`, linked to the reconciled Listing and its evidence. The legacy `listing.preferred` column is not used to derive `primary`. No backfill, price selection or ordering is derived from a Primary designation.

`currency_code` is stored as text in v1; a `currency` reference table can be introduced later if needed.

V17 adds FIRDS Listing reconciliation evidence alongside the canonical tables. `firds_listing_line_evidence` preserves the qualified source, source reference, retrieval time and effective date alongside the reported trading MIC, attested line identity, Venue, Symbol, currency, status and any documented MIC alias. `firds_listing_line` associates a stable attested line identity with one Listing UUID and references the admission evidence and last verified line evidence. Unresolved and conflicting evidence stays outside the canonical catalog. A distinct line cannot claim an occupied `venue_code + symbol` key. A same-line rename or correction keeps the Listing UUID and its series.

`firds_listing_lifecycle_evidence` and `firds_listing_primary_evidence` retain explicit events separately from line snapshots. Only effective events attributed to the same Listing can change its lifecycle. Same-day contradictory designation and revocation also clear the recorded Primary without removing the evidence. Verified future-effective line evidence can be applied across later fulls; a conflicting CFI leaves the verified classification in place and does not invalidate independent Listing evidence.

### `data_provider`

Stores Data Providers known by the service. Provider-specific runtime settings such as credentials, rate limits, and endpoint URLs should live in configuration, not necessarily in this table.

```sql
create table data_provider (
  provider_code text primary key,
  name text not null,
  enabled boolean not null default true,
  created_at timestamptz not null,
  updated_at timestamptz not null
);
```

### `provider_identifier`

Maps Data Provider-specific identifiers to canonical Financial Instruments or Listings. Discovery Search candidates are not stored here until they are acquired as canonical records.

```sql
create table provider_identifier (
  id uuid primary key,
  provider_code text not null references data_provider (provider_code),
  provider_identifier text not null,
  financial_instrument_id uuid null references financial_instrument (id),
  listing_id uuid null references listing (id),
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint provider_identifier_unique
    unique (provider_code, provider_identifier),
  constraint provider_identifier_one_target_check
    check (
      (financial_instrument_id is not null and listing_id is null)
      or
      (financial_instrument_id is null and listing_id is not null)
    )
);

create index provider_identifier_financial_instrument_id_idx
  on provider_identifier (financial_instrument_id)
  where financial_instrument_id is not null;

create index provider_identifier_listing_id_idx
  on provider_identifier (listing_id)
  where listing_id is not null;
```

### `observed_price`

Stores daily unadjusted OHLCV Observed Prices for a single Listing. The natural key is one price record per Listing and price date.

```sql
create table observed_price (
  listing_id uuid not null references listing (id),
  price_date date not null,
  open numeric(20, 8) null,
  high numeric(20, 8) null,
  low numeric(20, 8) null,
  close numeric(20, 8) not null,
  adjusted_close numeric(20, 8) null,
  volume numeric(30, 0) null,
  status text not null,
  data_provider_code text not null references data_provider (provider_code),
  retrieved_at timestamptz not null,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  primary key (listing_id, price_date),

  constraint observed_price_status_check
    check (status in ('provisional', 'final')),
  constraint observed_price_open_non_negative_check
    check (open is null or open >= 0),
  constraint observed_price_high_non_negative_check
    check (high is null or high >= 0),
  constraint observed_price_low_non_negative_check
    check (low is null or low >= 0),
  constraint observed_price_close_non_negative_check
    check (close >= 0),
  constraint observed_price_adjusted_close_non_negative_check
    check (adjusted_close is null or adjusted_close >= 0),
  constraint observed_price_volume_non_negative_check
    check (volume is null or volume >= 0)
);

create index observed_price_listing_latest_idx
  on observed_price (listing_id, price_date desc);

create index observed_price_retrieved_at_idx
  on observed_price (retrieved_at);
```

`observed_price` uses a composite primary key instead of a UUID because ingestion needs idempotent upserts by Listing and date, and price history is queried as a Listing time series.

Ingestion upserts may update a provisional record to final for the same `(listing_id, price_date)`. A final record should not normally become provisional again, but provider corrections may update final price values while keeping `status = 'final'` and refreshing `retrieved_at`.

Latest price endpoints query `observed_price` directly using `(listing_id, price_date desc)` in v1. No separate `latest_price` table is required initially.

### Current price facts (V16)

Final close uses `observed_price` with Final status and the Listing's Market Calendar. `delayed_trade` stores eligible executions separately by Listing, session date and stable execution identifier. It preserves the execution MIC, execution instant, price in the Listing's trading currency, provenance and cancellation state. A writer must establish execution eligibility and attribution before storage (decision #58). Correct an execution under its existing identity and mark a cancellation on the existing row so the next valid execution within the session remains selectable. The read orders valid rows by execution time.

`current_price_maintenance` records independent operational state for `delayed_trade` and `final_close` per Listing. It is separate from Universe membership and does not override usable stored prices. The migration does not qualify or enable any feed.

### `adjusted_price`

V12 stores one provider-supplied adjusted OHLCV bar per `(listing_id, price_date)` independently of `observed_price`. The Listing supplies trading currency, and `price_date` is its Venue session date, independent of the retrieval timestamp. Each row carries the winning provider, retrieval time, verified OHLC basis, volume treatment, methodology and any known Venue differences. Writers must verify the source conventions before admission (ADR 0007); database checks constrain the supported vocabulary but cannot verify provider claims. No feed is enabled by this migration.

### `dividend`

Stores cash distributions associated with Financial Instruments.

```sql
create table dividend (
  id uuid primary key,
  financial_instrument_id uuid not null references financial_instrument (id),
  ex_date date not null,
  payment_date date null,
  amount numeric(20, 8) not null,
  currency_code text not null,
  data_provider_code text not null references data_provider (provider_code),
  retrieved_at timestamptz not null,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint dividend_amount_non_negative_check
    check (amount >= 0),
  constraint dividend_unique
    unique (financial_instrument_id, ex_date, amount, currency_code)
);

create index dividend_financial_instrument_ex_date_idx
  on dividend (financial_instrument_id, ex_date desc);
```

### `corporate_action`

Stores v1 Corporate Actions associated with Financial Instruments.

```sql
create table corporate_action (
  id uuid primary key,
  financial_instrument_id uuid not null references financial_instrument (id),
  action_type text not null,
  effective_date date not null,
  ratio_numerator numeric(30, 10) null,
  ratio_denominator numeric(30, 10) null,
  target_financial_instrument_id uuid null references financial_instrument (id),
  description text null,
  data_provider_code text not null references data_provider (provider_code),
  retrieved_at timestamptz not null,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint corporate_action_type_check
    check (action_type in ('split', 'reverse_split', 'merger')),
  constraint corporate_action_ratio_positive_check
    check (
      (ratio_numerator is null or ratio_numerator > 0)
      and
      (ratio_denominator is null or ratio_denominator > 0)
    ),
  constraint corporate_action_split_ratio_check
    check (
      action_type not in ('split', 'reverse_split')
      or
      (ratio_numerator is not null and ratio_denominator is not null)
    ),
  constraint corporate_action_unique
    unique (financial_instrument_id, action_type, effective_date)
);

create index corporate_action_financial_instrument_effective_date_idx
  on corporate_action (financial_instrument_id, effective_date desc);
```

For mergers, `target_financial_instrument_id` is nullable because the successor instrument may not be known or acquired when the action is first recorded.

### `etf_metadata`

Stores ETF-specific reference metadata as an optional one-to-one extension of `financial_instrument`.

```sql
create table etf_metadata (
  financial_instrument_id uuid primary key references financial_instrument (id),
  fund_manager text null,
  domicile_country text null,
  ter numeric(10, 6) null,
  replication text null,
  distribution_policy text null,
  benchmark text null,
  index_provider text null,
  data_provider_code text null references data_provider (provider_code),
  retrieved_at timestamptz null,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint etf_metadata_ter_non_negative_check
    check (ter is null or ter >= 0)
);
```

The `financial_instrument_id` should reference an instrument with `instrument_type = 'etf'`; this is enforced by application logic in v1 rather than a database trigger.

### `bond_metadata`

Stores bond-specific reference metadata as an optional one-to-one extension of `financial_instrument`. Bond analytics such as accrued interest, yield, duration, and clean/dirty price conversion are not stored here in v1.

```sql
create table bond_metadata (
  financial_instrument_id uuid primary key references financial_instrument (id),
  maturity_date date null,
  coupon numeric(12, 6) null,
  coupon_frequency text null,
  currency_code text null,
  bond_type text null,
  data_provider_code text null references data_provider (provider_code),
  retrieved_at timestamptz null,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint bond_metadata_coupon_non_negative_check
    check (coupon is null or coupon >= 0)
);
```

The `financial_instrument_id` should reference an instrument with `instrument_type = 'bond'`; this is enforced by application logic in v1 rather than a database trigger. `bond_type` and `coupon_frequency` remain nullable text fields in v1 because provider classifications vary and several categories can overlap.

### `backfill_request` (legacy)

V7 remains applied. No current workflow creates, resumes, converts or deletes these five-year or event requests. Jobs derive eligibility from current Listing membership and recover missing history without a fixed years limit.

```sql
create table backfill_request (
  id uuid primary key,
  subject_type text not null,
  subject_id uuid not null,
  data_type text not null,
  from_date date not null,
  to_date date not null,
  status text not null,
  allow_partial_history boolean not null default true,
  created_at timestamptz not null,
  updated_at timestamptz not null,

  constraint backfill_request_subject_type_check
    check (subject_type in ('financial_instrument', 'listing')),
  constraint backfill_request_data_type_check
    check (data_type in ('metadata', 'dividend', 'corporate_action', 'observed_price')),
  constraint backfill_request_status_check
    check (status in ('pending', 'running', 'completed', 'failed', 'cancelled')),
  constraint backfill_request_date_range_check
    check (from_date <= to_date)
);
```

Legacy pending/running rows remain unique per subject and data type.

### `instrument_discovery_request`

Tracks asynchronous acquisition by Provider Identifier, supplied directly or from Discovery Search. Candidate hints are not persisted. The requested code need not reference an existing Data Provider; an unknown or disabled provider becomes a recorded failure without creating a provider record. The result IDs, evidence reference and retrieval time are committed with successful canonical admission in one transaction. Workers can reclaim a running request after a five-minute lease; a stale worker cannot complete it. Requests do not change Universe membership.

```sql
create table instrument_discovery_request (
  id uuid primary key,
  provider_code text not null,
  provider_identifier text not null,
  status text not null default 'pending'
    check (status in ('pending', 'running', 'completed', 'failed')),
  created_at timestamptz not null default now(),
  started_at timestamptz null,
  source_reference text null,
  retrieved_at timestamptz null,
  completed_at timestamptz null,
  result_financial_instrument_id uuid null references financial_instrument (id),
  result_listing_id uuid null references listing (id),
  failure_reason text null,
  check ((status in ('completed', 'failed')) = (completed_at is not null)),
  check ((status = 'completed') = (result_financial_instrument_id is not null)),
  check ((status = 'failed') = (failure_reason is not null))
);

create index instrument_discovery_work on instrument_discovery_request (created_at)
  where status in ('pending', 'running');
```

### `provider_raw_response`

Optionally stores temporary raw Data Provider responses as ingestion evidence for debugging and reprocessing. Raw responses are not canonical Market Data Service facts and are subject to retention cleanup and provider license constraints.

```sql
create table provider_raw_response (
  id uuid primary key,
  provider_code text not null references data_provider (provider_code),
  purpose text not null,
  request_key text null,
  retrieved_at timestamptz not null,
  expires_at timestamptz not null,
  payload jsonb not null,
  created_at timestamptz not null
);

create index provider_raw_response_expires_at_idx
  on provider_raw_response (expires_at);

create index provider_raw_response_provider_retrieved_at_idx
  on provider_raw_response (provider_code, retrieved_at desc);
```

### `data_availability_status`

Stores granular Data Availability by subject and data type. The summary `data_availability` fields on `financial_instrument` and `listing` remain useful for simple API responses, while this table captures whether specific data categories are available, stale, or unavailable.

```sql
create table data_availability_status (
  subject_type text not null,
  subject_id uuid not null,
  data_type text not null,
  status text not null,
  reason text null,
  checked_at timestamptz not null,
  updated_at timestamptz not null,

  primary key (subject_type, subject_id, data_type),

  constraint data_availability_status_subject_type_check
    check (subject_type in ('financial_instrument', 'listing')),
  constraint data_availability_status_data_type_check
    check (data_type in ('metadata', 'latest_price', 'price_history', 'dividends', 'corporate_actions')),
  constraint data_availability_status_status_check
    check (status in ('available', 'stale', 'unavailable'))
);

create index data_availability_status_status_idx
  on data_availability_status (status);
```

PostgreSQL cannot enforce a polymorphic foreign key from `(subject_type, subject_id)` to both `financial_instrument` and `listing`; application logic enforces subject validity in v1.

## Deferred tables

V1 uses Spring scheduling, structured logs and per-provider request spacing, quotas and retry/backoff. Override the defaults with `market-data.ingestion.providers.<provider>.spacing` (1s), `.attempts` (3 total), and `.backoff` (1s, doubled after each transient failure). Set `.quotas[0].requests` and `.quotas[0].window` (and further entries as needed) for rolling quotas; each attempt counts, including retries. The weekly FIRDS full uses `market-data.firds.cron` (Sunday at 06:00 UTC by default).

Final daily OHLCV and delayed-trade schedules are registered independently by qualified feed integrations. Final maintenance checks current Listing membership and reevaluates due closes before each historical window. Stored Final dates are the price checkpoint; missing dates and exhausted failures remain eligible on the next run. Each validated window is stored in one transaction for its Listing. A stored Final is not replaced by a Provisional or by another provider's values. Current-refresh outcomes are recorded separately per fact; historical work does not overwrite the outcome of a current close refresh.

There are no `ingestion_job` or `ingestion_job_item` tables. Legacy backfill requests are not consumed by these jobs; dashboards and manual retry management are deferred.

## Market Calendar days (V10)

`market_calendar_day` is keyed by `venue.calendar_code` and Venue-local `session_date`. Supply one row per covered date, including closures (all instants null). Trading days carry `opens_at` and `closes_at` as offset-bearing instants, plus `final_expected_at` when a publication deadline is established. Use distinct calendar codes for schedules with different deadlines. A missing row is unknown coverage. V10 seeds no schedules or feed windows.
