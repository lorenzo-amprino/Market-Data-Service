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
        if (!insertFull(snapshot)) {
            return;
        }
        transfer(reports, new ReportBatch(snapshot.full().release(), null));
        reconcileClassification(snapshot.full().release());
    }

    @Override
    @Transactional
    public void stagePart(FirdsFull full, int partNumber, Reports reports) {
        if (partNumber < 1 || partNumber > full.sources().size()) {
            throw new IllegalArgumentException("Invalid FIRDS archive part");
        }
        if (!lockUnpublishedImport(full)) {
            return;
        }
        int inserted = jdbc.update("""
                insert into firds_full_import_part (release_date, part_number)
                values (?, ?) on conflict do nothing
                """, full.release(), partNumber);
        if (inserted != 0) {
            transfer(reports, new ReportBatch(full.release(), partNumber));
        }
    }

    @Override
    @Transactional
    public void publishStaged(Snapshot snapshot) {
        FirdsFull full = snapshot.full();
        if (!lockUnpublishedImport(full)) {
            return;
        }
        int count = jdbc.queryForObject("select count(*) from firds_full_import_part where release_date = ?",
                Integer.class, full.release());
        if (count != full.sources().size()) {
            throw new IllegalStateException("Incomplete FIRDS release " + full.release());
        }
        if (insertFull(snapshot)) {
            jdbc.update("""
                    insert into firds_report (release_date, report_number, isin, reported_name, cfi,
                                              trading_mic, technical_mic)
                    select release_date, row_number() over (order by part_number, report_number),
                           isin, reported_name, cfi, trading_mic, technical_mic
                    from firds_full_import_report where release_date = ?
                    """, full.release());
            reconcileClassification(full.release());
        }
        jdbc.update("delete from firds_full_import where release_date = ?", full.release());
    }

    private boolean lockUnpublishedImport(FirdsFull full) {
        jdbc.update("""
                insert into firds_full_import (release_date, sources) values (?, ?) on conflict do nothing
                """, full.release(), full.sources().toArray(String[]::new));
        var sources = jdbc.queryForObject("""
                select sources from firds_full_import where release_date = ? for update
                """, (rs, row) -> List.of((String[]) rs.getArray(1).getArray()), full.release());
        if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from firds_full where release_date = ?)",
                Boolean.class, full.release()))) {
            jdbc.update("delete from firds_full_import where release_date = ?", full.release());
            return false;
        }
        if (!full.sources().equals(sources)) {
            throw new IllegalStateException("FIRDS archive manifest changed for " + full.release());
        }
        return true;
    }

    private boolean insertFull(Snapshot snapshot) {
        var full = snapshot.full();
        return jdbc.update("""
                insert into firds_full (release_date, sources, retrieved_at)
                values (?, ?, ?) on conflict (release_date) do nothing
                """, full.release(), full.sources().toArray(String[]::new), Timestamp.from(snapshot.retrievedAt())) != 0;
    }

    private void transfer(Reports reports, ReportBatch batch) {
        reports.transferTo(batch);
        batch.flush();
        if (batch.count == 0) {
            throw new IllegalStateException("Empty FIRDS archive");
        }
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
                where instrument.universe_member
                  and (instrument.classification_release is null
                       or instrument.classification_release < excluded.classification_release)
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
        readReports(release, sink, false);
    }

    @Override
    @Transactional(readOnly = true)
    public void readForReferenceMaintenance(LocalDate release, Consumer<FirdsReport> sink) {
        readReports(release, sink, true);
    }

    private void readReports(LocalDate release, Consumer<FirdsReport> sink, boolean enrolledOnly) {
        jdbc.query(connection -> {
            var statement = connection.prepareStatement("""
                    select r.isin, r.reported_name, r.cfi, r.trading_mic, r.technical_mic
                    from firds_report r where r.release_date = ?
                      and (not ? or exists (select from financial_instrument i where i.isin = r.isin
                                            and i.classification_release is not null and i.universe_member))
                    order by r.isin, r.trading_mic, r.report_number
                    """);
            statement.setObject(1, release);
            statement.setBoolean(2, enrolledOnly);
            statement.setFetchSize(BATCH_SIZE);
            return statement;
        }, (RowCallbackHandler) rs -> sink.accept(new FirdsReport(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5))));
    }

    private class ReportBatch implements Consumer<FirdsReport> {
        private final LocalDate release;
        private final Integer part;
        private final List<Object[]> rows = new ArrayList<>(BATCH_SIZE);
        private long count;

        ReportBatch(LocalDate release, Integer part) {
            this.release = release;
            this.part = part;
        }

        @Override
        public void accept(FirdsReport report) {
            ++count;
            if (part == null) {
                rows.add(new Object[] { release, count, report.isin(), report.reportedName(),
                        report.cfi(), report.tradingMic(), report.technicalMic() });
            } else {
                rows.add(new Object[] { release, part, count, report.isin(), report.reportedName(),
                        report.cfi(), report.tradingMic(), report.technicalMic() });
            }
            if (rows.size() == BATCH_SIZE) {
                flush();
            }
        }

        void flush() {
            if (!rows.isEmpty()) {
                jdbc.batchUpdate(part == null ? """
                        insert into firds_report (release_date, report_number, isin, reported_name,
                            cfi, trading_mic, technical_mic) values (?, ?, ?, ?, ?, ?, ?)
                        """ : """
                        insert into firds_full_import_report (release_date, part_number, report_number, isin, reported_name,
                            cfi, trading_mic, technical_mic) values (?, ?, ?, ?, ?, ?, ?, ?)
                        """, rows);
                rows.clear();
            }
        }
    }
}
