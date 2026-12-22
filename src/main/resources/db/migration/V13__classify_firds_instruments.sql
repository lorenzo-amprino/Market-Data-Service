alter table financial_instrument
  add column cfi_group text,
  add column classification_release date references firds_full (release_date),
  drop constraint financial_instrument_type_check,
  add constraint financial_instrument_classification_check check (
    (instrument_type in ('stock', 'bond') and cfi_group is null)
    or (instrument_type = 'etf' and (cfi_group is null or cfi_group = 'CE'))
    or (instrument_type = 'collective_investment_vehicle' and cfi_group is not null
        and cfi_group in ('CI', 'CB', 'CH', 'CS', 'CF', 'CP', 'CM'))
  );
