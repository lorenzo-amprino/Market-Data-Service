# Listing price maintenance

Supersedes ADR 0015. Decisions: [#43](https://github.com/lorenzo-amprino/Market-Data-Service/issues/43) and [#54](https://github.com/lorenzo-amprino/Market-Data-Service/issues/54).

Membership expresses continuing maintenance intent. Financial Instrument membership covers reference data only. Explicit Listing membership enables Final daily unadjusted OHLCV recovery and refresh and latest delayed trade refresh, each subject to feed qualification. New closes after the session take priority over historical windows. Windowed recovery uses quotas and checkpoints to reach the oldest compatible history available. Delayed trades run separately.

Check current Listing membership before starting further work, including each new window. Unenrollment preserves stored facts. Reenrollment makes missing history eligible again. Reads never schedule or expedite work. ADR 0011 remains in force.

Adopt this policy directly before release. Leave legacy requests untouched and ignore them, including pending and running requests. Dividend and Corporate Action ingestion is deferred; saved events remain readable.
