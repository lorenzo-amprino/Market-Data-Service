package com.lamprino.marketdata.application.ingestion;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lamprino.marketdata.domain.model.UniverseMembership;
import com.lamprino.marketdata.domain.repository.UniverseMembershipRepository;

@Service
public class UniverseMembershipService {

    private final UniverseMembershipRepository repository;

    public UniverseMembershipService(UniverseMembershipRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public Optional<UniverseMembership> setFinancialInstrumentMembership(UUID instrumentId, boolean member) {
        if (!repository.updateFinancialInstrumentMembership(instrumentId, member)) {
            return Optional.empty();
        }
        return repository.findFinancialInstrumentMembership(instrumentId);
    }

    @Transactional
    public Optional<UniverseMembership> setListingMembership(UUID listingId, boolean member) {
        if (!repository.updateListingMembership(listingId, member)) {
            return Optional.empty();
        }
        return repository.findListingMembership(listingId);
    }
}
