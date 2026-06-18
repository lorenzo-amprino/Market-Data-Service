package com.lamprino.marketdata.provider.yahoo;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "market-data.providers.yahoo")
public record YahooFinanceProviderProperties(String baseUrl) {

    public YahooFinanceProviderProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://query1.finance.yahoo.com";
        }
    }
}
