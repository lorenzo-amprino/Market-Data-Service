package com.lamprino.marketdata.persistence.jdbc;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.firds.FirdsCensus;
import com.lamprino.marketdata.domain.firds.FirdsFull;
import com.lamprino.marketdata.domain.firds.FirdsReport;

@Repository
public class JdbcFirdsCensus implements FirdsCensus {
    private static final int BATCH_SIZE = 1000;
    private final JdbcTemplate jdbc;

    public JdbcFirdsCensus(@Lazy JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void publish(Snapshot snapshot, Reports reports) {
        var full = snapshot.full();
        int inserted = jdbc.update("""
                insert into firds_full (release_date, sources, retrieved_at)
                values (?, ?, ?) on conflict (release_date) do nothing
                """, full.release(), full.sources().toArray(String[]::new), Timestamp.from(snapshot.retrievedAt()));
        if (inserted == 0) {
            return;
        }
        var batch = new ReportBatch(full.release());
        reports.transferTo(batch);
        batch.flush();
        if (batch.count == 0) {
            throw new IllegalStateException("Empty FIRDS release");
        }
        reconcileClassification(full.release());
    }

    private void reconcileClassification(LocalDate release) {
        // ESMA validates ISIN check digits and ISO 10962 attributes before publication.
        // Check the supported group and compare every reported CFI before any catalog write.
        jdbc.update("""
                with reports as (
                    select isin, cfi,
                           nullif(regexp_replace(reported_name, '^[[:space:]]+|[[:space:]]+$', '', 'g'), '') as name
                    from firds_report
                    where release_date = ? and isin ~ '^[A-Z]{2}[A-Z0-9]{9}[0-9]$'
                ),
                coherent as (
                    select isin, left(min(cfi), 2) as cfi_group,
                           case when count(distinct name) = 1 then min(name) end as verified_name
                    from reports
                    group by isin
                    having min(cfi) = max(cfi) and min(cfi) ~ '^C[EIBHSFPM][A-Z]{4}$'
                )
                insert into financial_instrument as instrument (
                    id, isin, name, instrument_type, cfi_group, classification_release,
                    status, data_availability, universe_member, created_at, updated_at
                )
                select gen_random_uuid(), coherent.isin, coalesce(existing.name, coherent.verified_name),
                       case when coherent.cfi_group = 'CE' then 'etf' else 'collective_investment_vehicle' end,
                       coherent.cfi_group, ?, 'active', 'available', true, now(), now()
                from coherent
                left join financial_instrument existing on existing.isin = coherent.isin
                where existing.id is not null or coherent.verified_name is not null
                order by coherent.isin
                on conflict (isin) where isin is not null do update set
                    instrument_type = excluded.instrument_type,
                    cfi_group = excluded.cfi_group,
                    classification_release = excluded.classification_release,
                    updated_at = excluded.updated_at
                where instrument.classification_release is null
                   or instrument.classification_release < excluded.classification_release
                """, release, release);
    }

    @Override
    public Optional<Snapshot> latest() {
        return jdbc.query("""
                select release_date, sources, retrieved_at from firds_full order by release_date desc limit 1
                """, (rs, row) -> new Snapshot(new FirdsFull(rs.getObject(1, LocalDate.class),
                List.of((String[]) rs.getArray(2).getArray())), rs.getTimestamp(3).toInstant())).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public void read(LocalDate release, Consumer<FirdsReport> sink) {
        jdbc.query(connection -> {
            var statement = connection.prepareStatement("""
                    select isin, reported_name, cfi, trading_mic, technical_mic
                    from firds_report where release_date = ? order by isin, trading_mic, report_number
                    """);
            statement.setObject(1, release);
            statement.setFetchSize(BATCH_SIZE);
            return statement;
        }, (RowCallbackHandler) rs -> sink.accept(new FirdsReport(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5))));
    }

    private class ReportBatch implements Consumer<FirdsReport> {
        private final LocalDate release;
        private final List<Object[]> rows = new ArrayList<>(BATCH_SIZE);
        private long count;

        ReportBatch(LocalDate release) {
            this.release = release;
        }

        @Override
        public void accept(FirdsReport report) {
            rows.add(new Object[] { release, ++count, report.isin(), report.reportedName(),
                    report.cfi(), report.tradingMic(), report.technicalMic() });
            if (rows.size() == BATCH_SIZE) {
                flush();
            }
        }

        void flush() {
            if (!rows.isEmpty()) {
                jdbc.batchUpdate("""
                        insert into firds_report (release_date, report_number, isin, reported_name,
                            cfi, trading_mic, technical_mic) values (?, ?, ?, ?, ?, ?, ?)
                        """, rows);
                rows.clear();
            }
        }
    }
}
