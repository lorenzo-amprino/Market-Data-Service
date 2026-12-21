# Use a single provider winner per normalized fact

Market Data Service v1 selects one Data Provider as the source for each normalized market data fact. There is no prescribed provider order. A fallback can be enabled only after verifying that it delivers the same fact for the same Listing, currency and session with materially equivalent methodology. Ingestion does not merge conflicting provider values; Data Provenance identifies the winning source. See the [v1 steering resolution](https://github.com/lorenzo-amprino/Market-Data-Service/issues/60#issuecomment-7921687204).

For [FIRDS classification](0019-classify-instruments-from-coherent-firds-fulls.md), the weekly ESMA FIRDS full is the exclusive source. When it cannot resolve the classification, keep the last verified classification without falling back to another provider.
