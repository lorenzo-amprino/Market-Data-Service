# Classify Financial Instruments from coherent FIRDS fulls

Per [decision #50](https://github.com/lorenzo-amprino/Market-Data-Service/issues/50) and [decision #55](https://github.com/lorenzo-amprino/Market-Data-Service/issues/55), only the CFI in a complete ESMA weekly category C FULINS release determines the FIRDS classification of a Financial Instrument. Interpret the group according to ISO 10962:2015: `CE` maps to `etf`; `CI`, `CB`, `CH`, `CS`, `CF`, `CP` and `CM` map to `collective_investment_vehicle`. `CM` is a defined group.

All reports for an ISIN in the release must agree on the full CFI, including the characters after the group. When the evidence is conflicting or indeterminate, retain it in the census and leave the last verified classification in place. A later coherent release updates type, group and release provenance together for enrolled instruments, preserving the UUID, Listings, membership and stored ETF metadata. An ETF obtained outside FIRDS may have no verified group.

New admission also requires an ISIN and an unambiguous reported name. See [FIRDS census and admission](0017-use-seeded-and-on-demand-universe-growth.md) and [Financial Instrument and Listing separation](0005-separate-financial-instruments-from-listings.md).
