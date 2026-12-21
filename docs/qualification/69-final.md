# Final daily OHLCV: no-go for all five sample Listings

**21 December 2026 · [#69](https://github.com/lorenzo-amprino/Market-Data-Service/issues/69) / [v1](https://github.com/lorenzo-amprino/Market-Data-Service/issues/1).**
No source below qualifies for refresh, backfill or `final_close` on any session.
No feed enabled, priority assigned or fallback nominated. This result leaves the
catalog and the separate delayed-trade and adjusted-history decisions independent.

## T1 evidence matrix

Scope: scheduled acquisition for one noncommercial owner, retained normalized
history and backups, read through that owner's authenticated private API.
Each **F** means fail to qualify, including missing proof. Identity requires a
match from the actual daily data to the target line, beyond the documentary
Venue references in the [#51 sample and linked instrument pages](https://github.com/lorenzo-amprino/Market-Data-Service/blob/3bfb30565fd897d56bbcac334e05475cbbceea32/docs/discovery/fonti-prezzi-gratuite.md).

| Candidate | ISIN | Venue / symbol | Currency | Rights | Access | Identity | Coverage | Semantics | Cadence |
|---|---|---|---|---|---|---|---|---|---|
| Yahoo VWCE.MI | IE00BK5BQT80 | ETFP VWCE | EUR | F | F | F | F | F | F |
| Yahoo XEON.MI | LU0290358497 | ETFP XEON | EUR | F | F | F | F | F | F |
| Yahoo NTSG.MI | IE00077IIPQ8 | ETFP NTSG | EUR | F | F | F | F | F | F |
| Yahoo VWCE.DE | IE00BK5BQT80 | XETR VWCE | EUR | F | F | F | F | F | F |
| Yahoo XEON.DE | LU0290358497 | XETR XEON | EUR | F | F | F | F | F | F |
| Milan public EOD | IE00BK5BQT80 | ETFP VWCE | EUR | F | F | F | F | F | F |
| Milan public EOD | LU0290358497 | ETFP XEON | EUR | F | F | F | F | F | F |
| Milan public EOD | IE00077IIPQ8 | ETFP NTSG | EUR | F | F | F | F | F | F |
| Deutsche Börse history export | IE00BK5BQT80 | XETR VWCE | EUR | F | F | F | F | F | F |
| Deutsche Börse history export | LU0290358497 | XETR XEON | EUR | F | F | F | F | F | F |

The [#52 comparison window](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7913796050)
is 14–18 December 2026. Compare completed sessions against each Venue's Market
Calendar (Europe/Rome or Europe/Berlin), including eligible auctions. No verified
daily rows for comparison here: expected session sets, actual gaps, oldest
available session, per-field differences and revision timing remain unknown.
No target-environment Final requests were authorized for this check; successful
repeatability, quotas, latency and publication windows are unmeasured across
all rows. No provider/retrieval timestamp pair exists for an accepted bar.

## Evidence behind the failures

- **Yahoo via yfinance (history candidate only).** [Italian terms §2](https://legal.yahoo.com/ie/it/yahoo/terms/otos/index.html)
  require prior express authorization for automated collection. No such permission
  or grant covering retention, backups and private API use was established.
  #51 records daily rows on all five pages with split-adjusted Close. The
  [pinned client](https://github.com/ranaroussi/yfinance/blob/76a51077463d0d493fd11c6dfb5790d26c01f5c3/yfinance/utils.py#L510-L527)
  scales O/H/L by Adj Close divided by Close and substitutes Adj Close.
  Disabling that step cannot undo upstream adjustments or certify original
  O/H/L or volume. Suffixes alone cannot resolve the MIC. Quote delays and
  a daily date provide no Final marker or publication deadline.
- **ETFplus Milan.** The [Listino example](https://www.borsaitaliana.it/borsa/etf/listino-ufficiale.html?isin=IE00BK5BQT80&mic=ETFP&lang=it)
  distinguishes official and closing reference prices. #51 found recent
  displayed values for VWCE and XEON; no complete NTSG series was demonstrated.
  No supported free scheduled EOD channel with applicable storage and service
  rights, original O/H/L/C and volume conventions or consolidation deadline
  was established. [Two local downloads](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7914312212)
  tested a different product. The local 21 December trade file has 638 VWCE,
  1,469 XEON and 26 NTSG candidate rows by ISIN, all ETFP/EUR. Its header
  supplies execution price and quantity without Listing Symbol, daily fields
  or finality. These counts precede eligibility and correction checks.
  [Delayed-data terms](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7912375317)
  cannot establish rights for the EOD product.
- **Xetra.** [Download Price History](https://live.deutsche-boerse.com/en/disclaimer-en)
  grants free noncommercial website download subject to its conditions.
  Scheduled extraction, retained copies and API use remain unresolved.
  The [adjustment note](https://live.deutsche-boerse.com/en/adjusted-prices)
  supports default unadjusted historical **close** only. The linked #52 check
  reported HTTP 403 for VWCE with and without `mic=XETR`; neither ETF has a
  verified export here. The marketplace selector requires disambiguation from
  Frankfurt. O/H/L, volume basis, session inclusion and finalization remain
  unverified. The [shelved minute files](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7913725485)
  cannot certify a Final bar.

## Reproduce the evidence review

Local Linux workspace, 21 December 2026. Read public terms, documentation,
source and tracker evidence only, plus the owner's existing CSV read-only.
No provider price request, consent workaround, polling or payload archive.
The first three checks returned the permission, licence and close wording above.

```sh
curl -fsSL --max-time 25 https://legal.yahoo.com/ie/it/yahoo/terms/otos/index.html | sed -E 's/<[^>]*>/ /g' | grep -oiE '.{0,100}automatizzat.{0,260}' | head -1
curl -fsSL --max-time 25 https://live.deutsche-boerse.com/en/disclaimer-en | sed -E 's/<[^>]*>/ /g' | grep -oE 'Download Price History.{0,670}' | head -1
curl -fsSL --max-time 25 https://live.deutsche-boerse.com/en/adjusted-prices | sed -E 's/<[^>]*>/ /g' | grep -oiE '.{0,80}closing price.{0,150}' | head -1
gh api 'repos/ranaroussi/yfinance/contents/yfinance/utils.py?ref=76a51077463d0d493fd11c6dfb5790d26c01f5c3' --jq .content | base64 -d | sed -n '510,527p'
gh api 'repos/lorenzo-amprino/Market-Data-Service/contents/docs/discovery/fonti-prezzi-gratuite.md?ref=3bfb30565fd897d56bbcac334e05475cbbceea32' --jq .content | base64 -d
gh issue view 52 --json comments --jq '.comments[].body'
gh issue view 59 --json comments --jq '.comments[].body'
gh api repos/lorenzo-amprino/Market-Data-Service/issues/comments/7921687204 --jq .body
```

Optional local cross-check from the original workspace only, with the supplied
CSV (SHA-256 `439002d37c411545db50e1c66ea30a55ac66ce8a2b5f70da466c309031f4f71e`):

```sh
f=docs/discovery/Trades_ETFSFunds_current_trading_day.csv
sha256sum "$f"
sed -n '2p' "$f"
awk -F, 'NR>2 && $3~/IE00BK5BQT80|LU0290358497|IE00077IIPQ8/{n[substr($1,2,10),$3,$15,$7]++} END{for(k in n)print k,n[k]}' SUBSEP=: "$f"
```

Under [#59](https://github.com/lorenzo-amprino/Market-Data-Service/issues/59)
and [approved steering](https://github.com/lorenzo-amprino/Market-Data-Service/issues/60#issuecomment-7921687204),
exact Venue equality is optional; unadjusted values and documented differences
are required. Reopen only with permission and repeated, timestamped same-line
checks covering all five fields, corporate actions, session gaps and time from
close through stable publication. No adjusted or delayed value fills a gap.
Any future fallback requires the same fact, Listing, currency and session,
materially equivalent methodology and [one winner](../adr/0012-single-provider-winner-per-normalized-fact.md).
