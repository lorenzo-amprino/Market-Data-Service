package com.lamprino.marketdata.provider.alphavantage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "market-data.providers.alpha-vantage")
public record AlphaVantageProviderProperties(String baseUrl, String apiKey, String outputSize) {

    public AlphaVantageProviderProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://www.alphavantage.co";
        }
        if (apiKey == null) {
            apiKey = "";
        }
        if (outputSize == null || outputSize.isBlank()) {
            outputSize = "compact";
        }
    }
}
