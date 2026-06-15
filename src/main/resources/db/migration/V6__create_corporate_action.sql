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

create index corporate_action_retrieved_at_idx
  on corporate_action (retrieved_at);
