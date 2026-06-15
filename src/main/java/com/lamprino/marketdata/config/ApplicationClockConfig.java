package com.lamprino.marketdata.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ApplicationClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
