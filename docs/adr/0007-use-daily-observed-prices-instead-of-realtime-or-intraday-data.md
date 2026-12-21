# Use daily observed prices instead of realtime or intraday data in v1

## Provider-supplied adjusted history ([decision #59](https://github.com/lorenzo-amprino/Market-Data-Service/issues/59#issuecomment-7915738502))

Consumers may explicitly request a separate adjusted series. Admit a source only after verifying its OHLC adjustment basis and volume treatment independently; field names and client options are insufficient evidence. Document known differences from official Venue bars. Official equivalence is optional. This decision qualifies no feed.

ADR 0012 permits one winning source per fact. Fallback requires the same Listing, currency and session with materially equivalent OHLC basis, volume treatment and methodology. Never fill gaps across series. Optional Adjusted Close remains a field on an Observed Price. Latest Price and Final close use only unadjusted Observed Prices, with Final close requiring a Final bar.

## Daily scope

Market Data Service v1 will maintain historical daily observed price series for Listings, including unadjusted OHLCV values and the daily close needed by consumers to understand how an instrument moved over time. V1 deliberately excludes realtime quotes, intraday bars, and internally calculated adjusted OHLCV series because daily observed data is sufficient for the initial portfolio and analytics use cases while avoiding the higher provider cost, rate-limit pressure, licensing complexity, storage volume, and normalization ambiguity of realtime or intraday market data.

The [current-price decision #53](https://github.com/lorenzo-amprino/Market-Data-Service/issues/53#issuecomment-7891458008) allows a separate latest Delayed Trade fact. Its execution time and price come from an eligible execution attributed unambiguously to the canonical Listing ([decision #58](https://github.com/lorenzo-amprino/Market-Data-Service/issues/58#issuecomment-7915068374)). It does not form an intraday bar or substitute for an unadjusted Final close. The Listing's Market Calendar determines which session is eligible (ADR 0014).
