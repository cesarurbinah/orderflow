package io.github.cesarurbinah.orderflow.common;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reintenta los eventos que no llegaron a Kafka, por ejemplo porque el broker estaba caído. */
@Component
class EventResubmissionJob {

    private final IncompleteEventPublications publications;
    private final Duration olderThan;

    EventResubmissionJob(IncompleteEventPublications publications,
            @Value("${orderflow.events.resubmit-after}") Duration olderThan) {
        this.publications = publications;
        this.olderThan = olderThan;
    }

    @Scheduled(fixedDelayString = "${orderflow.events.resubmit-interval}",
            initialDelayString = "${orderflow.events.resubmit-interval}")
    void resubmit() {
        publications.resubmitIncompletePublicationsOlderThan(olderThan);
    }
}
