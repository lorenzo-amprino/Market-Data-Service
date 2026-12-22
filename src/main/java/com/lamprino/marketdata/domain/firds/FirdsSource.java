package com.lamprino.marketdata.domain.firds;

import java.util.List;
import java.util.function.Consumer;

public interface FirdsSource {
    FirdsFull latest();

    void read(FirdsFull full, Consumer<FirdsReport> sink);

    default void readPart(FirdsFull full, int partNumber, Consumer<FirdsReport> sink) {
        read(new FirdsFull(full.release(), List.of(full.sources().get(partNumber - 1))), sink);
    }
}
