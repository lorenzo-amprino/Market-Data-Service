create table market_calendar_day (
  calendar_code text not null,
  session_date date not null,
  opens_at timestamptz,
  closes_at timestamptz,
  final_expected_at timestamptz,
  primary key (calendar_code, session_date),
  check (
    (opens_at is null and closes_at is null and final_expected_at is null)
    or (opens_at is not null and closes_at is not null and opens_at < closes_at
        and (final_expected_at is null or final_expected_at >= closes_at))
  )
);
