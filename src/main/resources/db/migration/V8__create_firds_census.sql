create table firds_full (
  release_date date primary key,
  provider text not null default 'ESMA FIRDS',
  sources text[] not null check (cardinality(sources) > 0),
  retrieved_at timestamptz not null
);

create table firds_report (
  release_date date not null references firds_full (release_date),
  report_number bigint not null,
  isin text not null,
  reported_name text,
  cfi text not null check (cfi like 'C%'),
  trading_mic text not null,
  technical_mic text,
  primary key (release_date, report_number)
);

create index firds_report_reconciliation_idx on firds_report (release_date, isin, trading_mic);
