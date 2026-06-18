package com.lamprino.marketdata.provider.common;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import com.lamprino.marketdata.provider.alphavantage.AlphaVantageProviderProperties;
import com.lamprino.marketdata.provider.yahoo.YahooFinanceProviderProperties;

@Configuration
@EnableConfigurationProperties({YahooFinanceProviderProperties.class, AlphaVantageProviderProperties.class})
class DataProviderHttpConfig {

    @Bean
    RestTemplate dataProviderRestTemplate(RestTemplateBuilder builder) {
        return builder.build();
    }
}
