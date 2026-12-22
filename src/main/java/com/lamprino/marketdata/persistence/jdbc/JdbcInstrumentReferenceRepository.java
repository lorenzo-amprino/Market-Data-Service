package com.lamprino.marketdata.persistence.jdbc;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.repository.InstrumentReferenceRepository;

@Repository
class JdbcInstrumentReferenceRepository implements InstrumentReferenceRepository {
    private final JdbcClient db;

    JdbcInstrumentReferenceRepository(@Lazy JdbcClient db) {
        this.db = db;
    }

    @Override
    public List<Target> findEnrolledOutsideFirds(String provider) {
        return db.sql("""
                select i.id as instrument_id, i.isin, min(p.provider_identifier) as identifier
                from financial_instrument i
                left join listing l on l.financial_instrument_id = i.id
                join provider_identifier p on (p.financial_instrument_id = i.id or p.listing_id = l.id)
                join data_provider d on d.provider_code = p.provider_code and d.enabled
                where p.provider_code = ? and i.universe_member and i.isin is not null
                  and i.classification_release is null
                group by i.id
                having count(distinct p.provider_identifier) = 1
                order by i.id
                """).param(provider).query(Target.class).list();
    }

    @Override
    @Transactional
    public void refresh(Target target, String provider, Evidence evidence, Instant retrievedAt) {
        var current = db.sql("""
                select i.id from financial_instrument i
                where i.id = :id and i.isin = :isin and i.universe_member and i.classification_release is null
                  and exists (select from provider_identifier p
                              join data_provider d on d.provider_code = p.provider_code and d.enabled
                              left join listing l on l.id = p.listing_id
                              where p.provider_code = :provider and p.provider_identifier = :identifier
                                and coalesce(p.financial_instrument_id, l.financial_instrument_id) = i.id)
                for no key update
                """).param("id", target.instrumentId()).param("isin", target.isin()).param("provider", provider)
                .param("identifier", target.identifier()).query(UUID.class).optional();
        if (current.isEmpty() || !evidence.verifies(target)) {
            return;
        }
        int updated = db.sql("""
                insert into instrument_reference_provenance (financial_instrument_id, provider_code,
                    provider_identifier, source_reference, retrieved_at)
                values (?, ?, ?, ?, ?)
                on conflict (financial_instrument_id) do update set
                    provider_identifier = excluded.provider_identifier, source_reference = excluded.source_reference,
                    retrieved_at = excluded.retrieved_at
                where instrument_reference_provenance.provider_code = excluded.provider_code
                  and instrument_reference_provenance.retrieved_at < excluded.retrieved_at
                """).params(target.instrumentId(), provider, target.identifier(), evidence.reference(),
                retrievedAt.atOffset(ZoneOffset.UTC)).update();
        if (updated != 0) {
            db.sql("update financial_instrument set name = ?, status = ?, updated_at = now() where id = ?")
                    .params(evidence.name(), evidence.status(), target.instrumentId()).update();
        }
    }
}
