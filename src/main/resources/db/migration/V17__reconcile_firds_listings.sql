create table firds_listing_line_evidence (
  id bigint generated always as identity primary key,
  release_date date not null references firds_full (release_date),
  isin text,
  trading_mic text,
  line_key text,
  venue_code text,
  venue_name text,
  timezone text,
  calendar_code text,
  symbol text,
  currency_code text,
  status text,
  alias_reference text,
  change_kind text,
  source text not null,
  reference text not null,
  retrieved_at timestamptz not null,
  effective_date date,
  complete boolean not null,
  unique nulls not distinct (release_date, isin, trading_mic, line_key, venue_code, venue_name, timezone,
    calendar_code, symbol, currency_code, status, alias_reference, change_kind, source, reference, effective_date)
);

create table firds_listing_lifecycle_evidence (
  id bigint generated always as identity primary key,
  release_date date not null references firds_full (release_date),
  isin text,
  line_key text,
  status text,
  source text not null,
  reference text not null,
  retrieved_at timestamptz not null,
  effective_date date,
  unique nulls not distinct (isin, line_key, status, source, reference, effective_date)
);

create table firds_listing_line (
  line_key text primary key,
  listing_id uuid not null unique references listing (id),
  admission_evidence_id bigint not null references firds_listing_line_evidence (id),
  last_line_evidence_id bigint not null references firds_listing_line_evidence (id),
  last_lifecycle_evidence_id bigint references firds_listing_lifecycle_evidence (id)
);

create table firds_listing_primary_evidence (
  id bigint generated always as identity primary key,
  release_date date not null references firds_full (release_date),
  isin text,
  authority text,
  line_key text,
  source text not null,
  reference text not null,
  retrieved_at timestamptz not null,
  effective_date date,
  unique nulls not distinct (isin, authority, line_key, source, reference, effective_date)
);
