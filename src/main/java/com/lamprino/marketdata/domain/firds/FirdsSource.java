package com.lamprino.marketdata.domain.firds;

import java.util.function.Consumer;

public interface FirdsSource {
    FirdsFull latest();

    void read(FirdsFull full, Consumer<FirdsReport> sink);
}
