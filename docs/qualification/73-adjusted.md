# #73 — Adjusted daily Listing history: Yahoo Finance via yfinance

**NO-GO · 21 December 2026 · 0 of 5 Listings qualified.** No express permission
for automated collection was evidenced. No feed was queried or enabled. This
decision covers only the adjusted series in [#1](https://github.com/lorenzo-amprino/Market-Data-Service/issues/1)
and follows [#52](https://github.com/lorenzo-amprino/Market-Data-Service/issues/52#issuecomment-7914531670),
[#59](https://github.com/lorenzo-amprino/Market-Data-Service/issues/59) and
[#60](https://github.com/lorenzo-amprino/Market-Data-Service/issues/60#issuecomment-7921687204).

## Evidence contract (T1)

Pass requires documented rights and repeatable observations of the same
Listing through the proposed channel from the target environment. **Fail**
includes missing evidence. The [20 December #51 report and its Venue references](https://github.com/lorenzo-amprino/Market-Data-Service/blob/3bfb30565fd897d56bbcac334e05475cbbceea32/docs/discovery/fonti-prezzi-gratuite.md)
establish the comparison targets and report daily rows on five Yahoo pages.
These are prior page observations only. Each row below evaluates the Yahoo
history channel via yfinance.

| Provider Identifier | Target ISIN | MIC / symbol / currency | Rights | Access | Identity | Sessions & coverage | OHLC | Volume | Cadence |
|---|---|---|---|---|---|---|---|---|---|
| VWCE.MI | IE00BK5BQT80 | ETFP / VWCE / EUR | Fail | Fail | Fail | Fail | Fail | Fail | Fail |
| XEON.MI | LU0290358497 | ETFP / XEON / EUR | Fail | Fail | Fail | Fail | Fail | Fail | Fail |
| NTSG.MI | IE00077IIPQ8 | ETFP / NTSG / EUR | Fail | Fail | Fail | Fail | Fail | Fail | Fail |
| VWCE.DE | IE00BK5BQT80 | XETR / VWCE / EUR | Fail | Fail | Fail | Fail | Fail | Fail | Fail |
| XEON.DE | LU0290358497 | XETR / XEON / EUR | Fail | Fail | Fail | Fail | Fail | Fail | Fail |

### Why the gates failed

- **Rights.** [Yahoo Italy terms §2](https://legal.yahoo.com/ie/it/yahoo/terms/otos/index.html)
  require prior express authorization for automated access or collection for
  any purpose and restrict competing or substitute databases. No permission
  was established for acquisition, PostgreSQL retention and backups, or
  serving normalized history to internal consumers. The [independent client's
  personal-use notice](https://github.com/ranaroussi/yfinance/blob/0.2.66/README.md)
  supplies no such grant.
- **Access and cadence.** Zero target feed attempts. Repeatability, quotas,
  throttling, supported windows, publication lag after close and revision
  cadence are unmeasured. The `.MI` and `.DE` quote delays reported in #51
  cannot establish daily history publication times.
- **Identity, sessions and coverage.** No returned metadata binds each series
  to the stated ISIN, trading segment, symbol and EUR line. A suffix cannot
  establish ETFP versus XMIL. No dates were reconciled to ETFP (Europe/Rome)
  or XETR (Europe/Berlin) Market Calendars and Listing lifetimes. First and
  last available session, missing or duplicate days, holiday handling and
  inclusion of incomplete sessions remain unknown for each row.
- **OHLC.** #51 records Yahoo's split-adjusted Close and further dividend
  and/or capital-gain distribution adjustments to Adj Close. In [yfinance
  0.2.66](https://github.com/ranaroussi/yfinance/blob/0.2.66/yfinance/utils.py#L445-L498),
  `auto_adjust` scales O/H/L by `Adj Close / Close` and replaces Close with
  Adj Close. The parser can default Adj Close to Close when the indicator
  is absent. Disabling scaling preserves upstream adjustments. Neither path
  verifies the original O/H/L basis or event factors across splits and
  distributions for these lines. Client scaling alone cannot attest a
  provider-supplied series.
- **Volume and Venue differences.** That scaling function leaves volume
  alone; the [history path](https://github.com/ranaroussi/yfinance/blob/0.2.66/yfinance/scrapers/history.py#L470-L493)
  fills missing volume with zero and casts to integer. A zero therefore
  cannot prove no trades. Yahoo's upstream split, distribution and trade
  inclusion conventions remain unknown. #51 saw **122,385 vs 247,277**
  units for XEON.MI on 9 December (Yahoo vs Euronext Live); cause unknown.
  Adjusted prices can differ from as-traded Venue prices. Exact Venue
  agreement is unnecessary; the adjustment and volume conventions are required.

## Reproduce the permitted checks

Local Linux x86_64, 21 December 2026; public legal text, source code and
existing research only. These checks returned the authorization clause,
client disclaimer, transformation and missing-value behavior described above.
The last command requires the historical #51 commit locally; the report
link above also identifies it.

```sh
uname -sm
curl -fsSL https://legal.yahoo.com/ie/it/yahoo/terms/otos/index.html |
  grep -ioE '.{0,95}automatizzati.{0,280}' | head -1
base=https://raw.githubusercontent.com/ranaroussi/yfinance/0.2.66
curl -fsSL "$base/README.md" | grep -iE 'personal use|rights|affiliated'
curl -fsSL "$base/yfinance/utils.py" | sed -n '445,462p;496,498p'
curl -fsSL "$base/yfinance/scrapers/history.py" | sed -n '470,493p'
git show 3bfb30565fd897d56bbcac334e05475cbbceea32:docs/discovery/fonti-prezzi-gratuite.md
```

Reopen only with documented rights. For each line, repeat authorized target
reads across sessions, record Yahoo as provider, retrieval instants, client
version and settings, quota observations and publication/revision times.
Match returned identity to effective Venue evidence, enumerate calendar gaps
and compare OHLC and volume separately around documented events against
provider methodology and independent Venue observations. Retain evidence
references and summaries within granted rights.

No fallback is nominated. Any future fallback requires the same fact, Listing,
currency and session, materially equivalent methodology including OHLC and
volume conventions, and [one winning provider](../adr/0012-single-provider-winner-per-normalized-fact.md).
Only explicit requests may select adjusted history. It stays separate from
optional Adjusted Close, unadjusted Observed Prices, Latest Price and Final
close. Neither series fills gaps in the other.
