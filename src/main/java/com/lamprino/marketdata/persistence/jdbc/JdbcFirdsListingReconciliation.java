package com.lamprino.marketdata.persistence.jdbc;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Batch;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Lifecycle;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Line;
import com.lamprino.marketdata.domain.firds.FirdsListingEvidence.Primary;
import com.lamprino.marketdata.domain.firds.FirdsListingReconciliation;

@Repository
class JdbcFirdsListingReconciliation implements FirdsListingReconciliation {
    private final JdbcTemplate jdbc;
    private final JdbcClient db;

    JdbcFirdsListingReconciliation(@Lazy JdbcTemplate jdbc, @Lazy JdbcClient db) {
        this.jdbc = jdbc;
        this.db = db;
    }

    @Override
    @Transactional
    public void reconcile(LocalDate release, Instant asOf, List<Batch> evidence) {
        if (!db.sql("select exists(select from firds_full where release_date = ?)").param(release)
                .query(Boolean.class).single()) {
            return;
        }
        jdbc.execute("lock table firds_listing_line in share row exclusive mode");
        for (var batch : evidence) {
            storeLines(release, batch.lines());
            storeLifecycle(release, batch.lifecycle());
            storePrimary(release, batch.primary());
        }
        // Acquisition locks the instrument before writing a Listing. Use the same order here, then
        // keep the lookup collision checks stable while applying the local decisions.
        db.sql("""
                select i.id from financial_instrument i where i.classification_release is not null
                  and (exists (select from firds_listing_line_evidence e where e.isin = i.isin and e.complete)
                       or exists (select from firds_listing_primary_evidence e where e.isin = i.isin))
                order by i.id for no key update
                """).query(UUID.class).list();
        jdbc.execute("lock table listing in share row exclusive mode");
        LocalDate today = asOf.atOffset(ZoneOffset.UTC).toLocalDate();
        applyLines(today, asOf);
        applyLifecycle(today, asOf);
        applyPrimary(today, asOf);
    }

    private void storeLines(LocalDate release, List<Line> lines) {
        jdbc.batchUpdate("""
                insert into firds_listing_line_evidence (release_date, isin, trading_mic, line_key, venue_code,
                    venue_name, timezone, calendar_code, symbol, currency_code, status, alias_reference, change_kind,
                    source, reference, retrieved_at, effective_date, complete)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                """, lines, 500, (statement, line) -> {
            var venue = line.venue();
            var proof = line.proof();
            Object[] values = {release, line.isin(), line.tradingMic(), line.lineKey(),
                    venue == null ? null : venue.code(), venue == null ? null : venue.name(),
                    venue == null ? null : venue.timezone(), venue == null ? null : venue.calendar(),
                    line.symbol(), line.currency(), line.status(), line.aliasReference(),
                    line.change() == null ? null : line.change().name(), proof.source(), proof.reference(),
                    Timestamp.from(proof.retrievedAt()), proof.effectiveDate(), line.complete()};
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
        });
    }

    private void applyLines(LocalDate today, Instant asOf) {
        var candidates = db.sql("""
                with reported as (
                    select e.*, i.id as instrument_id, coalesce(e.effective_date, e.release_date) as effective,
                           dense_rank() over (partition by e.isin, e.line_key, e.source
                               order by coalesce(e.effective_date, e.release_date) desc) as source_rank
                    from firds_listing_line_evidence e
                    join financial_instrument i on i.isin = e.isin
                    where i.classification_release is not null and i.universe_member and e.complete
                      and (e.release_date = (select max(release_date) from firds_full)
                           or e.effective_date > e.release_date)
                      and coalesce(e.effective_date, e.release_date) <= :today and e.retrieved_at <= :asOf
                      and exists (select from firds_report r where r.release_date = e.release_date
                                  and r.isin = e.isin and r.trading_mic = e.trading_mic)
                ), current_evidence as (
                    select * from reported where source_rank = 1
                ), coherent_mics as (
                    select trading_mic from current_evidence group by trading_mic
                    having count(distinct venue_code) = 1
                ), coherent_lines as (
                    select line_key from current_evidence group by line_key
                    having count(distinct (isin, venue_code, venue_name, timezone, calendar_code,
                                           symbol, currency_code, status, change_kind)) = 1
                ), coherent_venues as (
                    select venue_code from current_evidence group by venue_code
                    having count(distinct (venue_name, timezone, calendar_code)) = 1
                ), clear_lookup as (
                    select venue_code, symbol from current_evidence group by venue_code, symbol
                    having count(distinct line_key) = 1
                )
                select distinct on (e.line_key) e.id, e.line_key, e.instrument_id, e.venue_code,
                       e.venue_name, e.timezone, e.calendar_code, e.symbol, e.currency_code, e.status,
                       e.change_kind, e.effective
                from current_evidence e join coherent_lines using (line_key)
                join coherent_venues using (venue_code) join clear_lookup using (venue_code, symbol)
                join coherent_mics using (trading_mic)
                order by e.line_key, e.effective desc, e.id
                """).param("today", today).param("asOf", Timestamp.from(asOf))
                .query(Candidate.class).list();
        for (Candidate candidate : candidates) {
            applyLine(candidate);
        }
    }

    private void storeLifecycle(LocalDate release, List<Lifecycle> lifecycle) {
        jdbc.batchUpdate("""
                insert into firds_listing_lifecycle_evidence
                    (release_date, isin, line_key, status, source, reference, retrieved_at, effective_date)
                values (?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                """, lifecycle, 500, (statement, event) -> {
            statement.setObject(1, release);
            statement.setString(2, event.isin());
            statement.setString(3, event.lineKey());
            statement.setString(4, event.status());
            statement.setString(5, event.proof().source());
            statement.setString(6, event.proof().reference());
            statement.setTimestamp(7, Timestamp.from(event.proof().retrievedAt()));
            statement.setObject(8, event.proof().effectiveDate());
        });
    }

    private void applyLifecycle(LocalDate today, Instant asOf) {
        db.sql("""
                with effective as (
                    select b.listing_id, e.id, e.status,
                           dense_rank() over (partition by b.listing_id order by e.effective_date desc) as event_rank
                    from firds_listing_line b
                    join listing l on l.id = b.listing_id
                    join financial_instrument i on i.id = l.financial_instrument_id and i.universe_member
                    join firds_listing_line_evidence admission on admission.id = b.admission_evidence_id
                    join firds_listing_lifecycle_evidence e on e.line_key = b.line_key and e.isin = admission.isin
                    left join firds_listing_lifecycle_evidence previous on previous.id = b.last_lifecycle_evidence_id
                    where e.effective_date <= :today and e.retrieved_at <= :asOf
                      and e.effective_date >= coalesce(admission.effective_date, admission.release_date)
                      and (previous.id is null or e.effective_date >= previous.effective_date)
                      and e.status in ('active', 'suspended', 'delisted')
                ), resolved as (
                    select listing_id, min(id) as evidence_id, min(status) as status
                    from effective where event_rank = 1 group by listing_id having count(distinct status) = 1
                ), updated as (
                    update listing l set status = r.status, updated_at = now()
                    from resolved r where l.id = r.listing_id and l.status <> r.status returning l.id
                )
                update firds_listing_line b set last_lifecycle_evidence_id = r.evidence_id
                from resolved r where b.listing_id = r.listing_id
                  and b.last_lifecycle_evidence_id is distinct from r.evidence_id
                """).param("today", today).param("asOf", Timestamp.from(asOf)).update();
    }

    private void storePrimary(LocalDate release, List<Primary> primary) {
        jdbc.batchUpdate("""
                insert into firds_listing_primary_evidence
                    (release_date, isin, authority, line_key, source, reference, retrieved_at, effective_date)
                values (?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                """, primary, 500, (statement, event) -> {
            statement.setObject(1, release);
            statement.setString(2, event.isin());
            statement.setString(3, event.authority());
            statement.setString(4, event.lineKey());
            statement.setString(5, event.proof().source());
            statement.setString(6, event.proof().reference());
            statement.setTimestamp(7, Timestamp.from(event.proof().retrievedAt()));
            statement.setObject(8, event.proof().effectiveDate());
        });
    }

    private void applyPrimary(LocalDate today, Instant asOf) {
        var decisions = db.sql("""
                with effective as (
                    select e.id, e.isin, e.authority, e.line_key,
                           dense_rank() over (partition by e.isin, e.authority
                               order by e.effective_date desc) as event_rank
                    from firds_listing_primary_evidence e
                    where e.effective_date <= :today and e.retrieved_at <= :asOf and btrim(e.authority) <> ''
                      and (e.line_key is null or btrim(e.line_key) <> '')
                ), current_authorities as (
                    select isin, count(distinct row(line_key)) > 1 as conflicting,
                           min(line_key) as line_key, min(id) filter (where line_key is not null) as evidence_id
                    from effective where event_rank = 1 group by isin, authority
                ), designations as (
                    select isin, case when not bool_or(conflicting) and count(distinct line_key) = 1
                                      then min(line_key) end as line_key, min(evidence_id) as evidence_id
                    from current_authorities group by isin
                )
                select i.id as instrument_id, l.id as listing_id, d.evidence_id
                from designations d join financial_instrument i on i.isin = d.isin and i.universe_member
                left join firds_listing_line b on b.line_key = d.line_key
                left join listing l on l.id = b.listing_id and l.financial_instrument_id = i.id
                """).param("today", today).param("asOf", Timestamp.from(asOf)).query(PrimaryDecision.class).list();
        for (var decision : decisions) {
            if (decision.listingId() != null) {
                db.sql("""
                        insert into attested_primary_listing (financial_instrument_id, listing_id, evidence_id)
                        values (?, ?, ?) on conflict (financial_instrument_id) do update
                        set listing_id = excluded.listing_id, evidence_id = excluded.evidence_id
                        """).params(decision.instrumentId(), decision.listingId(), decision.evidenceId()).update();
            } else {
                db.sql("delete from attested_primary_listing where financial_instrument_id = ?")
                        .param(decision.instrumentId()).update();
            }
        }
    }

    private void applyLine(Candidate line) {
        if (!verifyVenue(line)) {
            return;
        }
        var existing = db.sql("""
                select l.id, l.financial_instrument_id, l.venue_code, l.symbol, l.currency_code,
                       coalesce(e.effective_date, e.release_date) as effective
                from firds_listing_line b join listing l on l.id = b.listing_id
                join firds_listing_line_evidence e on e.id = b.last_line_evidence_id
                where b.line_key = ?
                """).param(line.lineKey()).query(CanonicalLine.class).optional();
        if (existing.isEmpty()) {
            admit(line);
        } else {
            amend(line, existing.orElseThrow());
        }
    }

    private void amend(Candidate line, CanonicalLine existing) {
        if (!line.instrumentId().equals(existing.financialInstrumentId())
                || !line.effective().isAfter(existing.effective())) {
            return;
        }
        boolean sameVenueAndCurrency = line.venueCode().equals(existing.venueCode())
                && line.currencyCode().equals(existing.currencyCode());
        if ("SNAPSHOT".equals(line.changeKind())) {
            if (sameVenueAndCurrency && line.symbol().equals(existing.symbol())) {
                recordLineEvidence(line);
            }
            return;
        }
        if ("RENAME".equals(line.changeKind()) && !sameVenueAndCurrency) {
            return;
        }
        int updated = db.sql("""
                update listing set venue_code = ?, symbol = ?, currency_code = ?, updated_at = now()
                where id = ? and not exists (select from listing other where other.venue_code = ?
                                             and other.symbol = ? and other.id <> ?)
                """).params(line.venueCode(), line.symbol(), line.currencyCode(), existing.id(),
                line.venueCode(), line.symbol(), existing.id()).update();
        if (updated != 0) {
            recordLineEvidence(line);
        }
    }

    private void recordLineEvidence(Candidate line) {
        db.sql("update firds_listing_line set last_line_evidence_id = ? where line_key = ?")
                .params(line.id(), line.lineKey()).update();
    }

    private boolean verifyVenue(Candidate line) {
        db.sql("""
                insert into venue (venue_code, name, timezone, calendar_code, created_at, updated_at)
                values (?, ?, ?, ?, now(), now()) on conflict do nothing
                """).params(line.venueCode(), line.venueName(), line.timezone(), line.calendarCode()).update();
        return db.sql("""
                select exists(select from venue where venue_code = ? and name = ? and timezone = ? and calendar_code = ?)
                """).params(line.venueCode(), line.venueName(), line.timezone(), line.calendarCode())
                .query(Boolean.class).single();
    }

    private void admit(Candidate line) {
        if (!"SNAPSHOT".equals(line.changeKind())) {
            return;
        }
        db.sql("""
                insert into listing (id, financial_instrument_id, venue_code, symbol, currency_code, status,
                                     data_availability, created_at, updated_at)
                values (gen_random_uuid(), ?, ?, ?, ?, ?, 'unavailable', now(), now())
                on conflict (venue_code, symbol) do nothing
                """).params(line.instrumentId(), line.venueCode(), line.symbol(), line.currencyCode(), line.status())
                .update();
        db.sql("""
                insert into firds_listing_line (line_key, listing_id, admission_evidence_id, last_line_evidence_id)
                select ?, l.id, ?, ? from listing l where l.financial_instrument_id = ? and l.venue_code = ?
                    and l.symbol = ? and l.currency_code = ? and l.status = ?
                    and not exists (select from firds_listing_line b where b.listing_id = l.id)
                """).params(line.lineKey(), line.id(), line.id(), line.instrumentId(), line.venueCode(),
                line.symbol(), line.currencyCode(), line.status()).update();
    }

    private record Candidate(long id, String lineKey, UUID instrumentId, String venueCode, String venueName,
            String timezone, String calendarCode, String symbol, String currencyCode, String status,
            String changeKind, LocalDate effective) {}

    private record CanonicalLine(UUID id, UUID financialInstrumentId, String venueCode, String symbol,
            String currencyCode, LocalDate effective) {}

    private record PrimaryDecision(UUID instrumentId, UUID listingId, Long evidenceId) {}
}
