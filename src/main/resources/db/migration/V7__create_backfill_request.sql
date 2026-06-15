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

create index backfill_request_pending_idx
  on backfill_request (status, subject_type, data_type, created_at);

create unique index backfill_request_pending_unique
  on backfill_request (subject_type, subject_id, data_type)
  where status in ('pending', 'running');
