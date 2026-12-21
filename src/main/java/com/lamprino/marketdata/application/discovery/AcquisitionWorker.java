package com.lamprino.marketdata.application.discovery;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.lamprino.marketdata.domain.repository.AcquisitionRepository;
import com.lamprino.marketdata.domain.repository.AcquisitionRepository.IdentityConflictException;

@Service
public class AcquisitionWorker {
    private static final Logger LOG = LoggerFactory.getLogger(AcquisitionWorker.class);

    private final AcquisitionRepository requests;
    private final List<QualifiedAcquisitionProvider> providers;

    public AcquisitionWorker(AcquisitionRepository requests, List<QualifiedAcquisitionProvider> providers) {
        this.requests = requests;
        this.providers = providers;
    }

    @Scheduled(fixedDelay = 1000, initialDelay = 10000)
    public void processNext() {
        requests.claim().ifPresent(job -> {
            try {
                var provider = providers.stream()
                        .filter(p -> job.provider().equals(p.providerCode()) && p.acquisitionEnabled())
                        .findFirst();
                if (!job.enabled() || provider.isEmpty()) {
                    requests.fail(job, "provider_unavailable");
                    return;
                }
                var evidence = provider.get().verify(job.identifier());
                if (evidence == null || !evidence.verifies(job.identifier())) {
                    requests.fail(job, "unverified_identity");
                } else {
                    requests.complete(job, evidence);
                }
            } catch (IdentityConflictException conflict) {
                requests.fail(job, "identity_conflict");
            } catch (RuntimeException failure) {
                LOG.warn("Acquisition request {} failed ({})", job.id(), failure.getClass().getSimpleName());
                requests.fail(job, "acquisition_failed");
            }
        });
    }
}
