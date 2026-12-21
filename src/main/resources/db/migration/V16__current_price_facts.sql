create table delayed_trade (
  listing_id uuid not null references listing (id),
  session_date date not null,
  trade_id text not null check (btrim(trade_id) <> ''),
  execution_mic text not null check (execution_mic ~ '^[A-Z0-9]{4}$'),
  executed_at timestamptz not null,
  price numeric(20, 8) not null check (price >= 0),
  cancelled boolean not null default false,
  data_provider_code text not null references data_provider (provider_code),
  retrieved_at timestamptz not null check (retrieved_at >= executed_at),
  primary key (listing_id, session_date, trade_id)
);

create index delayed_trade_latest_valid_idx
  on delayed_trade (listing_id, session_date, executed_at desc, trade_id)
  where not cancelled;

create table current_price_maintenance (
  listing_id uuid not null references listing (id),
  fact text not null check (fact in ('delayed_trade', 'final_close')),
  state text not null check (state in ('maintained', 'not_maintained', 'provider_unavailable')),
  primary key (listing_id, fact)
);
