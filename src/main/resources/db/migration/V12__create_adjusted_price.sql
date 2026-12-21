create table adjusted_price (
  listing_id uuid not null references listing (id),
  price_date date not null,
  open numeric(20, 8) not null check (open >= 0),
  high numeric(20, 8) not null check (high >= 0),
  low numeric(20, 8) not null check (low >= 0),
  close numeric(20, 8) not null check (close >= 0),
  volume numeric(30, 0) not null check (volume >= 0),
  ohlc_adjustment_basis text not null
    check (ohlc_adjustment_basis in ('splits', 'distributions', 'splits_and_distributions')),
  volume_treatment text not null
    check (volume_treatment in ('unadjusted', 'splits', 'distributions', 'splits_and_distributions')),
  methodology text not null check (btrim(methodology) <> ''),
  venue_differences text,
  data_provider_code text not null references data_provider (provider_code),
  retrieved_at timestamptz not null,
  primary key (listing_id, price_date)
);
