create table instrument_discovery_request (
  id uuid primary key,
  provider_code text not null,
  provider_identifier text not null,
  status text not null default 'pending' check (status in ('pending','running','completed','failed')),
  created_at timestamptz not null default now(),
  started_at timestamptz,
  source_reference text,
  retrieved_at timestamptz,
  completed_at timestamptz,
  result_financial_instrument_id uuid references financial_instrument,
  result_listing_id uuid references listing,
  failure_reason text,
  check ((status in ('completed','failed')) = (completed_at is not null)),
  check ((status = 'completed') = (result_financial_instrument_id is not null)),
  check ((status = 'failed') = (failure_reason is not null))
);

create index instrument_discovery_work on instrument_discovery_request (created_at)
  where status in ('pending','running');
