package com.tripdesigner.ai.rag;

import com.tripdesigner.crawler.CrawlerService;
import com.tripdesigner.common.scheduling.DistributedJobLeaseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeCrawlerScheduler {

    private final CrawlerService crawlerService;
    private final DistributedJobLeaseService jobLeaseService;
    private final String schedulerOwnerId = UUID.randomUUID().toString();

    @Scheduled(cron = "0 0 3 * * ?")
    public void crawlAndIndexKnowledge() {
        if (!jobLeaseService.tryAcquire("legacy-knowledge-crawl", schedulerOwnerId, 7200)) {
            return;
        }
        try {
        log.info("[KnowledgeCrawlerScheduler] Starting daily knowledge crawl");
        Map<String, Object> result = crawlerService.crawlAllDestinations();
        log.info("[KnowledgeCrawlerScheduler] Daily crawl completed: {}", result);
        } finally {
            jobLeaseService.release("legacy-knowledge-crawl", schedulerOwnerId);
        }
    }
}
