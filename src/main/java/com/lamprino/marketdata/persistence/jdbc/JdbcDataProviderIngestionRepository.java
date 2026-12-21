package com.lamprino.marketdata.persistence.jdbc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import com.lamprino.marketdata.application.ingestion.DataProviderIngestionRepository;
import com.lamprino.marketdata.application.ingestion.NormalizedCorporateAction;
import com.lamprino.marketdata.application.ingestion.NormalizedDividend;
import com.lamprino.marketdata.application.ingestion.NormalizedObservedPrice;

@Repository
class JdbcDataProviderIngestionRepository implements DataProviderIngestionRepository {

    @Nullable
    private final JdbcTemplate jdbcTemplate;

    JdbcDataProviderIngestionRepository(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
    }

    @Override
    public void saveObservedPrices(UUID listingId, List<NormalizedObservedPrice> prices) {
        assertJdbcTemplateAvailable();
        OffsetDateTime now = OffsetDateTime.now();
        for (NormalizedObservedPrice price : prices) {
            ensureDataProvider(price.dataProvider(), now);
            jdbcTemplate.update("""
                    insert into observed_price (
                      listing_id, price_date, open, high, low, close, adjusted_close, volume,
                      status, data_provider_code, retrieved_at, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (listing_id, price_date) do update set
                      open = excluded.open,
                      high = excluded.high,
                      low = excluded.low,
                      close = excluded.close,
                      adjusted_close = excluded.adjusted_close,
                      volume = excluded.volume,
                      status = excluded.status,
                      data_provider_code = excluded.data_provider_code,
                      retrieved_at = excluded.retrieved_at,
                      updated_at = excluded.updated_at
                    where observed_price.status <> 'final'
                       or (excluded.status = 'final' and observed_price.data_provider_code = excluded.data_provider_code)
                    """, listingId, price.date(), price.open(), price.high(), price.low(), price.close(),
                    price.adjustedClose(), price.volume(), price.status(), price.dataProvider(), price.retrievedAt(), now, now);
        }
    }

    @Override
    public void saveDividends(UUID financialInstrumentId, List<NormalizedDividend> dividends) {
        assertJdbcTemplateAvailable();
        OffsetDateTime now = OffsetDateTime.now();
        for (NormalizedDividend dividend : dividends) {
            ensureDataProvider(dividend.dataProvider(), now);
            jdbcTemplate.update("""
                    insert into dividend (
                      id, financial_instrument_id, ex_date, payment_date, amount, currency_code,
                      data_provider_code, retrieved_at, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (financial_instrument_id, ex_date, amount, currency_code) do update set
                      payment_date = excluded.payment_date,
                      data_provider_code = excluded.data_provider_code,
                      retrieved_at = excluded.retrieved_at,
                      updated_at = excluded.updated_at
                    """, UUID.randomUUID(), financialInstrumentId, dividend.exDate(), dividend.paymentDate(),
                    dividend.amount(), dividend.currency(), dividend.dataProvider(), dividend.retrievedAt(), now, now);
        }
    }

    @Override
    public void saveCorporateActions(UUID financialInstrumentId, List<NormalizedCorporateAction> corporateActions) {
        assertJdbcTemplateAvailable();
        OffsetDateTime now = OffsetDateTime.now();
        for (NormalizedCorporateAction corporateAction : corporateActions) {
            ensureDataProvider(corporateAction.dataProvider(), now);
            jdbcTemplate.update("""
                    insert into corporate_action (
                      id, financial_instrument_id, action_type, effective_date, ratio_numerator,
                      ratio_denominator, target_financial_instrument_id, description,
                      data_provider_code, retrieved_at, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (financial_instrument_id, action_type, effective_date) do update set
                      ratio_numerator = excluded.ratio_numerator,
                      ratio_denominator = excluded.ratio_denominator,
                      target_financial_instrument_id = excluded.target_financial_instrument_id,
                      description = excluded.description,
                      data_provider_code = excluded.data_provider_code,
                      retrieved_at = excluded.retrieved_at,
                      updated_at = excluded.updated_at
                    """, UUID.randomUUID(), financialInstrumentId, corporateAction.actionType(), corporateAction.effectiveDate(),
                    corporateAction.ratioNumerator(), corporateAction.ratioDenominator(), corporateAction.targetInstrumentId(),
                    corporateAction.description(), corporateAction.dataProvider(), corporateAction.retrievedAt(), now, now);
        }
    }

    private void ensureDataProvider(String providerCode, OffsetDateTime now) {
        jdbcTemplate.update("""
                insert into data_provider (provider_code, name, enabled, created_at, updated_at)
                values (?, ?, true, ?, ?)
                on conflict (provider_code) do nothing
                """, providerCode, providerCode, now, now);
    }

    private void assertJdbcTemplateAvailable() {
        if (jdbcTemplate == null) {
            throw new IllegalStateException("Data Provider ingestion requires JDBC infrastructure");
        }
    }
}
