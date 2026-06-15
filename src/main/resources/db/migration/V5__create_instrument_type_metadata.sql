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
