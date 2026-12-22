create table instrument_reference_provenance (
  financial_instrument_id uuid primary key references financial_instrument (id),
  provider_code text not null references data_provider (provider_code),
  provider_identifier text not null,
  source_reference text not null,
  retrieved_at timestamptz not null
);
