package com.erp.erp_cloud.posting;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * C3: in the developer's PC the relay runs by itself every minute. In the
 * cloud this is off (application-prod.properties): Cloud Run may have zero
 * instances, so Cloud Scheduler calls /internal/posting-relay/run instead.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.posting.relay.scheduler.enabled", havingValue = "true")
public class PostingRelayScheduling {

    private final PostingRelayService relay;

    public PostingRelayScheduling(PostingRelayService relay) {
        this.relay = relay;
    }

    @Scheduled(initialDelayString = "${app.posting.relay.scheduler.initial-delay-ms:60000}",
            fixedDelayString = "${app.posting.relay.scheduler.delay-ms:60000}")
    public void run() {
        relay.runOnce(PostingRelayController.BATCH_SIZE);
    }
}
