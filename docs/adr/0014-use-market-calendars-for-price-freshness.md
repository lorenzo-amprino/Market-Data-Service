# Use Market Calendars for price freshness

Market Data Service v1 will evaluate latest-price freshness using the Market Calendar of the relevant Listing rather than a simple elapsed-time rule. This prevents weekends, holidays, and special trading closures from being treated as missing data, while allowing static calendar datasets or libraries with manual overrides for exceptional trading days.

Following [decision #53](https://github.com/lorenzo-amprino/Market-Data-Service/issues/53#issuecomment-7891458008), the latest delayed trade belongs to the most recent session that has opened, including the opening instant. Its session remains current across closures until another opens. A Final bar requires a completed session. A previous Final remains usable until the next publication deadline, when an older close becomes stale. Deadlines are supplied explicitly for the applicable schedule; no provider window is assumed. The default Latest Price may still select Provisional observations. Neither enrollment nor a failed refresh changes these boundaries.

Calendar days use the Venue timezone and explicit session instants. Missing coverage cannot establish a closure. If the required session cannot be verified, return `market_calendar_unavailable` and a null value. See [ADR 0016](0016-distinguish-missing-resources-from-unavailable-data.md).
