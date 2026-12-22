create table attested_primary_listing (
  financial_instrument_id uuid primary key references financial_instrument (id),
  listing_id uuid not null unique references firds_listing_line (listing_id),
  evidence_id bigint not null references firds_listing_primary_evidence (id)
);
