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

create index dividend_retrieved_at_idx
  on dividend (retrieved_at);
