package com.lamprino.marketdata.application.ingestion;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.model.UniverseMembership;
import com.lamprino.marketdata.domain.repository.InstrumentReferenceRepository;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Service
public class InstrumentReferenceMaintenance {
    private static final Logger LOG = LoggerFactory.getLogger(InstrumentReferenceMaintenance.class);
    private final InstrumentReferenceRepository references;
    private final UniverseMembershipRepository membership;
    private final ProviderCalls calls;
    private final Clock clock;

    public InstrumentReferenceMaintenance(InstrumentReferenceRepository references,
            UniverseMembershipRepository membership, ProviderCalls calls, Clock clock) {
        this.references = references;
        this.membership = membership;
        this.calls = calls;
        this.clock = clock;
    }

    public void run(QualifiedInstrumentReferenceFeed feed) {
        String provider = feed.providerCode();
        for (var target : references.findEnrolledOutsideFirds(provider)) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                calls.request(provider, () -> membership.findFinancialInstrumentMembership(target.instrumentId())
                        .filter(UniverseMembership::universeMember)
                        .flatMap(ignored -> feed.verify(target)))
                        .filter(evidence -> evidence.verifies(target))
                        .ifPresent(evidence -> references.refresh(target, provider, evidence, clock.instant()));
            } catch (RuntimeException failure) {
                LOG.warn("job=instrument_reference provider={} instrument={} status=refresh_failed",
                        provider, target.instrumentId(), failure);
            }
        }
    }
}
