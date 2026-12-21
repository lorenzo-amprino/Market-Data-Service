package com.lamprino.marketdata.domain.firds;

import java.time.LocalDate;
import java.util.List;

public record FirdsFull(LocalDate release, List<String> sources) {
    public FirdsFull {
        sources = List.copyOf(sources);
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("Missing FIRDS full sources");
        }
    }
}
