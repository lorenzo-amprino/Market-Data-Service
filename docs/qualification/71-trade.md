# Latest delayed trade — qualification #71

**2026-12-21 · NO-GO for every line below.** No feed enabled, no fallback
selected. Scope: unattended acquisition, retention and backup of the result,
and private authenticated access by the same non-commercial user. No third-party
distribution assessed. This finding concerns only `delayed_trade` in
[#1](https://github.com/lorenzo-amprino/Market-Data-Service/issues/1), under
[#60](https://github.com/lorenzo-amprino/Market-Data-Service/issues/60#issuecomment-7921687204).

## T1 — evidence by candidate Listing

FAIL includes insufficient evidence for deployment. Counts are observed rows
on December 21, **before** attribution. Milan columns show current day / last
15 minutes; Xetra columns show 12:41 / 13:03 UTC publication minutes.
All matches were EUR. Each gate must pass independently.

| Source, execution MIC | Candidate symbol / ISIN | Rows | Rights | Target access | Identity | Session coverage | Semantics | Cadence |
|---|---|---:|---|---|---|---|---|---|
| Euronext ETFplus ETFP | [VWCE](https://live.euronext.com/en/product/etfs/IE00BK5BQT80-ETFP) IE00BK5BQT80 | 638 / 11 | FAIL | FAIL | FAIL | FAIL | FAIL | FAIL |
| Euronext ETFplus ETFP | [XEON](https://live.euronext.com/it/product/etfs/LU0290358497-ETFP) LU0290358497 | 1469 / 33 | FAIL | FAIL | FAIL | FAIL | FAIL | FAIL |
| Euronext ETFplus ETFP | [NTSG](https://live.euronext.com/en/product/etfs/IE00077IIPQ8-ETFP) IE00077IIPQ8 | 26 / 0 | FAIL | FAIL | FAIL | FAIL | FAIL | FAIL |
| Deutsche Börse Xetra XETA | VWCE IE00BK5BQT80 | 2 / 3 | FAIL | FAIL | FAIL | FAIL | FAIL | FAIL |
| Deutsche Börse Xetra XETA | XEON LU0290358497 | 0 / 0 | FAIL | FAIL | FAIL | FAIL | FAIL | FAIL |

### Rights and operating evidence

- [EU 2025/1156 art. 25](https://publications.europa.eu/resource/cellar/a8109ff9-b858-11f0-b37f-01aa75ed71a1.0006.03/DOC_1#art_25)
  provides for automated extraction and minute updates subject to eligibility.
  Publication frequency establishes neither a client quota nor permission for
  any particular unattended HTTP route.
- **ETFplus:** [delayed data terms §§1–2, 5–8](https://www.euronext.com/sites/default/files/stld/terms_and_conditions_for_delayed_data.pdf)
  permit free download and use subject to distribution conditions, without
  completeness or timeliness guarantees. Retaining files, results and backups
  and serving the owner privately appear consistent with internal use; duration
  and this deployment are unspecified. Resolve the [site restrictions on systematic retrieval](https://connect2.euronext.com/it/legal/document/terms_of_use)
  for the scheduled route before use.
  [Local access PASS](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7914312212):
  Milan ETFs & Funds current day, two automatic HTTP 200 ZIPs at 13:53:08.952
  and 13:54:25.704 UTC, 41,036 then 41,215 rows (+179, all earlier rows
  retained). Latest publications 13:37:53.022 and 13:39:26.022. These are
  separate captures from the matrix. Neither the observed roughly 15-minute
  lag nor a proposed 20-minute refresh bounds execution age.
- **Xetra minute channel shelved** per [#52](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7914670779).
  [Portal terms review](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7912375317)
  supports personal non-commercial use; unattended consent, retention/backup
  and API scope remain unconfirmed. [Deutsche Börse](https://www.mds.deutsche-boerse.com/mds-en/real-time-data/Delayed-data)
  states 15-minute delay, minute updates and availability until midnight next
  business day. This describes provider availability. [Local minute files](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7913725485)
  shared 46 ISINs but zero transaction IDs. Skipped files leave gaps; the
  later minute cannot supply a Listing snapshot.
- Neither source has measured homelab repeatability, request limits, sustained
  latency, throttling or recovery across session boundaries. No new feed
  requests were authorized or made. Require permission and a supported route
  before measuring these over complete sessions and selecting a cadence.

### Attribution and validity

[Milan reference checks](https://github.com/lorenzo-amprino/Market-Data-Service/issues/49#issuecomment-7886100800)
support the three ETFP EUR lines. The linked product pages contained the
symbols, ISINs and ETFP on recheck; static HTML did not consistently show EUR.
The CSV supplies execution `Venue` and currency but no Listing symbol. Matching
publication MIC ETFP in these rows cannot prove uniqueness. The [previous Milan file](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7889474901)
also included ATFX. Neither the Milan filter nor operating MIC XMIL suffices.

Xetra publishes via XCEF across multiple execution MICs. The [December 18 consolidated sample](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7889874012)
had EUR VWCE on XETA (1,553) and XETU (1), and XEON on XETA (598).
Exclude XETU: common operating MIC XETR proves neither same-line attribution
nor eligibility. Under [#58](https://github.com/lorenzo-amprino/Market-Data-Service/issues/58#issuecomment-7915068374)
both are required across segments. For either source, require a unique match
to an attested, active canonical line and trading currency even on the same
segment. The samples lack that reconciliation; ISIN/MIC alone can be ambiguous.

Under [#53](https://github.com/lorenzo-amprino/Market-Data-Service/issues/53#issuecomment-7891458008)
select the latest valid **execution** in the most recent Listing Market Calendar
session begun, usable until next open. [Publication can cross a minute boundary](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7890672768).
All four samples distinguish execution and publication. Neither proves complete
eligible trading phases, late reports, holidays or rollover. No amendment or
cancellation observed: verify transaction ID scope, replacement and cancellation
linkage and replay that reselects the prior valid winner before qualification.
Preserve provider, retrieval instant, execution instant and session date;
sample publication times cannot establish retrieval time. After successful
acquisition with no valid execution, `no_trade_observed_for_session` conveys
only what was observed. Never substitute Final close. Any future fallback must
prove the same fact, Listing, currency, session and materially equivalent
methodology with [one winning provider](../adr/0012-single-provider-winner-per-normalized-fact.md).

## Repeatable checks

Linux, Python 3.12, local read-only discovery files on 2026-12-21. Run with
`D` pointing to the original `docs/discovery` directory. No payloads included.
Recheck public documents with `curl -fsSL --max-time 25 "$url"` using only
the regulation, terms, product and service description links above; inspect
the PDF as a document. For prior observations use `gh api repos/lorenzo-amprino/Market-Data-Service/issues/comments/7914312212 --jq .body`
or substitute the linked comment ID.

```sh
python3 - "$D" <<'PY'
import collections, csv, hashlib, json, pathlib, sys
for name in ['Trades_ETFSFunds_current_trading_day.csv', 'Trades_ETFSFunds_lat15mins.csv',
             'DETR-posttrade-2026-12-21T12_41.json', 'DETR-posttrade-2026-12-21T13_03.json']:
    f = pathlib.Path(sys.argv[1]) / name
    with f.open() as h:
        if f.suffix == '.csv':
            next(h)  # rights notice
            rows = list(csv.DictReader(h))
            keys = 'MifidInstrumentID Venue VenueOfPublication MifidCurrency TradingDateTime PublicationDateTime MmtModificationIndicator'
        else:
            rows = list(map(json.loads, h))
            keys = 'instrumentIdentificationCode venueOfExecution venueOfPublication priceCurrency tradingDateAndTime publicationDateAndTime flags'
    i,v,u,c,t,p,m = keys.split()
    print(name, hashlib.sha256(f.read_bytes()).hexdigest()[:12], len(rows),
          min(r[p] for r in rows), max(r[p] for r in rows), sum(r[t] != r[p] for r in rows))
    print(collections.Counter(r.get(m) for r in rows))
    print(collections.Counter((r[i],r[v],r[u],r[c]) for r in rows
          if r[i] in ('IE00BK5BQT80','LU0290358497','IE00077IIPQ8')))
PY
```

In order, SHA-256 prefixes / rows: `439002d37c41` / 39,581 (08:04:00–13:24:51 UTC),
`097492c88f65` / 1,482, `d726c69c2401` / 333, `148459f6beb7` / 452.
Execution and publication strings differ on every row. CSV modification
indicators were `-`; JSON flags were absent, `ALGO` or `ALGO,RFPT`.
