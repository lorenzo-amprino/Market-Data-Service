package com.lamprino.marketdata.config;

import java.time.ZoneOffset;
import java.util.TimeZone;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;

import com.lamprino.marketdata.application.ingestion.ListingPriceMaintenance;
import com.lamprino.marketdata.application.ingestion.QualifiedDelayedTradeFeed;
import com.lamprino.marketdata.application.ingestion.QualifiedFinalFeed;

@Configuration(proxyBeanMethods = false)
@Profile("!test")
@EnableScheduling
class IngestionScheduling implements SchedulingConfigurer {
    private final ListingPriceMaintenance maintenance;
    private final ObjectProvider<QualifiedFinalFeed> finalFeeds;
    private final ObjectProvider<QualifiedDelayedTradeFeed> delayedFeeds;

    IngestionScheduling(ListingPriceMaintenance maintenance, ObjectProvider<QualifiedFinalFeed> finalFeeds,
            ObjectProvider<QualifiedDelayedTradeFeed> delayedFeeds) {
        this.maintenance = maintenance;
        this.finalFeeds = finalFeeds;
        this.delayedFeeds = delayedFeeds;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar tasks) {
        finalFeeds.forEach(feed -> register(tasks, feed.cron(), () -> maintenance.runFinal(feed)));
        delayedFeeds.forEach(feed -> register(tasks, feed.cron(), () -> maintenance.runDelayed(feed)));
    }

    private void register(ScheduledTaskRegistrar tasks, String cron, Runnable job) {
        if (!Scheduled.CRON_DISABLED.equals(cron)) {
            tasks.addTriggerTask(job, new CronTrigger(cron, TimeZone.getTimeZone(ZoneOffset.UTC)));
        }
    }
}
