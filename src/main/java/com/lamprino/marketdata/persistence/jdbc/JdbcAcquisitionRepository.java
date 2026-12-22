package com.lamprino.marketdata.persistence.jdbc;

import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.model.AcquisitionEvidence;
import com.lamprino.marketdata.domain.repository.AcquisitionRepository;

@Repository
class JdbcAcquisitionRepository implements AcquisitionRepository {
    private final JdbcClient db;

    JdbcAcquisitionRepository(@Lazy JdbcClient db) {
        this.db = db;
    }

    @Override
    public UUID submit(String provider, String identifier) {
        UUID id = UUID.randomUUID();
        db.sql("insert into instrument_discovery_request(id, provider_code, provider_identifier) values (?, ?, ?)")
                .params(id, provider, identifier).update();
        return id;
    }

    @Override
    public Optional<State> find(UUID id) {
        return db.sql("""
                select id, status, result_financial_instrument_id as instrument_id, result_listing_id as listing_id,
                       failure_reason, created_at, completed_at from instrument_discovery_request where id = ?
                """).param(id).query(State.class).optional();
    }

    @Override
    public Optional<Job> claim() {
        return db.sql("""
                update instrument_discovery_request r set status = 'running', started_at = now()
                where id = (select id from instrument_discovery_request
                            where status = 'pending' or (status = 'running' and started_at < now() - interval '5 minutes')
                            order by created_at limit 1 for update skip locked)
                returning id, provider_code as provider, provider_identifier as identifier, started_at,
                    exists(select from data_provider p where p.provider_code = r.provider_code and p.enabled) as enabled
                """).query(Job.class).optional();
    }

    @Override
    public void fail(Job job, String reason) {
        db.sql("""
                update instrument_discovery_request set status = 'failed', failure_reason = ?, completed_at = now()
                where id = ? and status = 'running' and started_at = ?
                """).params(reason, job.id(), job.startedAt()).update();
    }

    @Override
    @Transactional
    public void complete(Job job, AcquisitionEvidence evidence) {
        // Serialize canonical admission per provider, including requests that cannot bind a Listing.
        boolean enabled = db.sql("select enabled from data_provider where provider_code = ? for update")
                .param(job.provider()).query(Boolean.class).optional().orElse(false);
        if (!enabled) {
            fail(job, "provider_unavailable");
            return;
        }
        int owned = db.sql("""
                update instrument_discovery_request set source_reference = ?, retrieved_at = now()
                where id = ? and status = 'running' and started_at = ?
                """).params(evidence.reference(), job.id(), job.startedAt()).update();
        if (owned == 0) {
            return;
        }
        UUID instrument = instrument(evidence);
        UUID listing = listing(instrument, evidence.verifiedLine());
        boolean instrumentTarget = evidence.target() == AcquisitionEvidence.Target.INSTRUMENT;
        if (instrumentTarget || listing != null) {
            bind(job, instrumentTarget ? instrument : null, instrumentTarget ? null : listing);
        }
        checkBinding(job, instrument, instrumentTarget, listing);
        db.sql("""
                update instrument_discovery_request set status = 'completed', completed_at = now(),
                   result_financial_instrument_id = ?, result_listing_id = ? where id = ?
                """).params(instrument, listing, job.id()).update();
    }

    private UUID instrument(AcquisitionEvidence evidence) {
        if (!evidence.requiresExistingClassification()) {
            db.sql("""
                    insert into financial_instrument(id, isin, name, instrument_type, status, data_availability,
                                                     created_at, updated_at)
                    values (gen_random_uuid(), ?, ?, ?, ?, 'available', now(), now()) on conflict do nothing
                    """).params(evidence.isin(), evidence.name(), evidence.instrumentType(), evidence.status()).update();
        }
        return db.sql("select id from financial_instrument where isin = ? and instrument_type = ? for update")
                .params(evidence.isin(), evidence.instrumentType()).query(UUID.class).optional()
                .orElseThrow(IdentityConflictException::new);
    }

    private UUID listing(UUID instrument, AcquisitionEvidence.Line line) {
        if (line == null) {
            return null;
        }
        db.sql("""
                insert into listing(id, financial_instrument_id, venue_code, symbol, currency_code, status,
                                    data_availability, created_at, updated_at)
                select gen_random_uuid(), ?, venue_code, ?, ?, ?, 'unavailable', now(), now()
                from venue where venue_code = ? on conflict do nothing
                """).params(instrument, line.symbol(), line.currency(), line.status(), line.venueCode()).update();
        return db.sql("""
                select id from listing where financial_instrument_id = ? and venue_code = ? and symbol = ?
                    and currency_code = ? and status = ? for update
                """).params(instrument, line.venueCode(), line.symbol(), line.currency(), line.status())
                .query(UUID.class).optional().orElse(null);
    }

    private void bind(Job job, UUID instrument, UUID listing) {
        db.sql("""
                insert into provider_identifier(id, provider_code, provider_identifier, financial_instrument_id,
                                                listing_id, created_at, updated_at)
                values (gen_random_uuid(), ?, ?, ?, ?, now(), now()) on conflict do nothing
                """).params(job.provider(), job.identifier(), instrument, listing).update();
    }

    private void checkBinding(Job job, UUID instrument, boolean instrumentTarget, UUID listing) {
        db.sql("""
                select coalesce(p.financial_instrument_id, l.financial_instrument_id) as instrument_id, p.listing_id
                from provider_identifier p left join listing l on l.id = p.listing_id
                where p.provider_code = ? and p.provider_identifier = ?
                """).params(job.provider(), job.identifier()).query(Binding.class).optional().ifPresent(binding -> {
            boolean bindingTargetsInstrument = binding.listingId() == null;
            if (!instrument.equals(binding.instrumentId()) || instrumentTarget != bindingTargetsInstrument
                    || (!instrumentTarget && listing != null && !listing.equals(binding.listingId()))) {
                throw new IdentityConflictException();
            }
        });
    }

    private record Binding(UUID instrumentId, UUID listingId) {}
}
