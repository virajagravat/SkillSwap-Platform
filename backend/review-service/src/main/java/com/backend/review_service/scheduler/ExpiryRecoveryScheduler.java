package com.backend.review_service.scheduler;

import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.repository.ReviewRepository;
import com.backend.review_service.service.ReviewExpiryService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs every 1 minute to recover any overdue exchanges missed by delayed messaging.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpiryRecoveryScheduler {

    private final ReviewRepository reviewRepository;
    private final ReviewExpiryService reviewExpiryService;

    @Value("${review.expiry.scheduler.enabled:true}")
    private boolean schedulerEnabled;

    @Scheduled(fixedDelay = 60000)
    public void scheduledRecovery() {
        if (!schedulerEnabled) {
            return;
        }
        runRecovery();
    }

    public int runRecovery() {
        Instant dbNow = reviewRepository.currentDatabaseTimestamp();
        List<UUID> overdueExchangeIds = reviewRepository.findOverdueExchangeIds(
                List.of(ReviewStatus.PENDING, ReviewStatus.SUBMITTED), dbNow);
        for (UUID exchangeId : overdueExchangeIds) {
            try {
                reviewExpiryService.processOverdueExchange(exchangeId);
            } catch (Exception ex) {
                log.error("Expiry recovery failed for exchangeId={}: {}", exchangeId, ex.getMessage(), ex);
            }
        }
        return overdueExchangeIds.size();
    }
}
