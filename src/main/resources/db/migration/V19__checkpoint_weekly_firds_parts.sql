create table firds_full_import (
  release_date date primary key,
  sources text[] not null check (cardinality(sources) > 0)
);

create table firds_full_import_part (
  release_date date not null references firds_full_import (release_date) on delete cascade,
  part_number integer not null check (part_number > 0),
  primary key (release_date, part_number)
);

create table firds_full_import_report (
  release_date date not null,
  part_number integer not null,
  report_number bigint not null,
  isin text not null,
  reported_name text,
  cfi text not null check (cfi like 'C%'),
  trading_mic text not null,
  technical_mic text,
  primary key (release_date, part_number, report_number),
  foreign key (release_date, part_number)
    references firds_full_import_part (release_date, part_number) on delete cascade
);
