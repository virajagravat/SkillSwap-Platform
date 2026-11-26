package com.backend.review_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.backend.review_service.dto.ModerationRequest;
import com.backend.review_service.dto.PublicReviewDto;
import com.backend.review_service.dto.ReviewResponseDto;
import com.backend.review_service.dto.SkillRatingAggregateDto;
import com.backend.review_service.dto.SkillRatingDto;
import com.backend.review_service.dto.SubmitReviewRequest;
import com.backend.review_service.dto.UpdateReviewDraftRequest;
import com.backend.review_service.dto.UserRatingAggregateDto;
import com.backend.review_service.entity.Review;
import com.backend.review_service.enums.ModerationAction;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.ForbiddenActionException;
import com.backend.review_service.exception.InvalidReviewStateException;
import com.backend.review_service.messaging.SessionCompletedEvent;
import com.backend.review_service.repository.ConsumerInboxEventRepository;
import com.backend.review_service.repository.OutboxEventRepository;
import com.backend.review_service.repository.OutboxPublishAttemptRepository;
import com.backend.review_service.repository.ReviewEligibleSkillRepository;
import com.backend.review_service.repository.ReviewModerationAuditRepository;
import com.backend.review_service.repository.ReviewRepository;
import com.backend.review_service.repository.SkillRatingAggregateRepository;
import com.backend.review_service.repository.SkillRatingRepository;
import com.backend.review_service.repository.UserRatingAggregateRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@SpringBootTest
class ReviewLifecycleAndModerationTest {

    @Autowired
    private SessionCompletionService sessionCompletionService;

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private ReviewExpiryService reviewExpiryService;

    @Autowired
    private ModerationService moderationService;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private ReviewEligibleSkillRepository eligibleSkillRepository;

    @Autowired
    private SkillRatingRepository skillRatingRepository;

    @Autowired
    private UserRatingAggregateRepository userAggregateRepository;

    @Autowired
    private SkillRatingAggregateRepository skillAggregateRepository;

    @Autowired
    private ReviewModerationAuditRepository auditRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublishAttemptRepository attemptRepository;

    @Autowired
    private ConsumerInboxEventRepository inboxRepository;

    @BeforeEach
    void cleanDb() {
        auditRepository.deleteAll();
        skillRatingRepository.deleteAll();
        eligibleSkillRepository.deleteAll();
        attemptRepository.deleteAll();
        outboxEventRepository.deleteAll();
        reviewRepository.deleteAll();
        userAggregateRepository.deleteAll();
        skillAggregateRepository.deleteAll();
        inboxRepository.deleteAll();
    }

    private UUID seedExchange(Instant completedAt) {
        UUID exchangeId = UUID.randomUUID();
        sessionCompletionService.processSessionCompleted(SessionCompletedEvent.builder()
                .eventId(UUID.randomUUID())
                .exchangeId(exchangeId)
                .completedAt(completedAt)
                .participantIds(List.of(1L, 2L))
                .teachingResponsibilities(List.of(
                        SessionCompletedEvent.TeachingResponsibility.builder()
                                .teacherId(2L)
                                .skillIds(List.of(100L))
                                .build(),
                        SessionCompletedEvent.TeachingResponsibility.builder()
                                .teacherId(1L)
                                .skillIds(List.of(200L))
                                .build()))
                .build());
        return exchangeId;
    }

    @Test
    void blindPublicationAndAggregatesWorkWhenBothSubmit() {
        UUID exchangeId = seedExchange(Instant.now());
        Review r1 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 1L).orElseThrow();
        Review r2 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 2L).orElseThrow();

        // Draft edit works while PENDING
        ReviewResponseDto draft = reviewService.updateDraft(r1.getReviewId(), 1L,
                UpdateReviewDraftRequest.builder().feedback("Initial draft").build());
        assertThat(draft.getStatus()).isEqualTo(ReviewStatus.PENDING);

        // User 1 submits -> stays SUBMITTED (blind)
        ReviewResponseDto afterFirstSubmit = reviewService.submitReview(r1.getReviewId(), 1L,
                SubmitReviewRequest.builder()
                        .overallRating(5)
                        .feedback("Great Java mentor")
                        .skillRatings(List.of(new SkillRatingDto(100L, 4)))
                        .build());
        assertThat(afterFirstSubmit.getStatus()).isEqualTo(ReviewStatus.SUBMITTED);
        assertThat(reviewService.getUserRatingAggregate(2L).getTotalReviews()).isZero();

        // User 2 cannot view User 1's unpublished review
        assertThatThrownBy(() -> reviewService.getReviewDetails(r1.getReviewId(), 2L, false))
                .isInstanceOf(ForbiddenActionException.class);

        // User 2 submits -> BOTH publish immediately
        reviewService.submitReview(r2.getReviewId(), 2L,
                SubmitReviewRequest.builder()
                        .overallRating(4)
                        .feedback("Helpful Python sessions")
                        .build());

        assertThat(reviewRepository.findById(r1.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.PUBLISHED);
        assertThat(reviewRepository.findById(r2.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.PUBLISHED);

        UserRatingAggregateDto user2Rating = reviewService.getUserRatingAggregate(2L);
        assertThat(user2Rating.getTotalReviews()).isEqualTo(1L);
        assertThat(user2Rating.getAverageRating()).isEqualByComparingTo(new BigDecimal("5.00"));

        SkillRatingAggregateDto skill100Rating = reviewService.getSkillRatingAggregate(100L);
        assertThat(skill100Rating.getTotalRatings()).isEqualTo(1L);
        assertThat(skill100Rating.getAverageRating()).isEqualByComparingTo(new BigDecimal("4.00"));

        Page<PublicReviewDto> publicReviews = reviewService.getPublicUserReviews(2L, PageRequest.of(0, 10));
        assertThat(publicReviews.getTotalElements()).isEqualTo(1L);

        // Editing published review is rejected
        assertThatThrownBy(() -> reviewService.updateDraft(r1.getReviewId(), 1L,
                UpdateReviewDraftRequest.builder().overallRating(1).build()))
                .isInstanceOf(InvalidReviewStateException.class);
    }

    @Test
    void concurrentSubmissionsPublishBothSafelyWithoutDuplicateAggregates() throws Exception {
        UUID exchangeId = seedExchange(Instant.now());
        Review r1 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 1L).orElseThrow();
        Review r2 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 2L).orElseThrow();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        try {
            Future<ReviewResponseDto> f1 = pool.submit(() -> {
                startGate.await();
                return reviewService.submitReview(r1.getReviewId(), 1L,
                        SubmitReviewRequest.builder().overallRating(5).build());
            });
            Future<ReviewResponseDto> f2 = pool.submit(() -> {
                startGate.await();
                return reviewService.submitReview(r2.getReviewId(), 2L,
                        SubmitReviewRequest.builder().overallRating(3).build());
            });
            startGate.countDown();
            f1.get();
            f2.get();
        } finally {
            pool.shutdownNow();
        }

        assertThat(reviewRepository.findById(r1.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.PUBLISHED);
        assertThat(reviewRepository.findById(r2.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.PUBLISHED);
        assertThat(reviewService.getUserRatingAggregate(2L).getTotalReviews()).isEqualTo(1L);
        assertThat(reviewService.getUserRatingAggregate(1L).getTotalReviews()).isEqualTo(1L);
    }

    @Test
    void validatesIneligibleSkillsHtmlAndDeadline() {
        UUID exchangeId = seedExchange(Instant.now());
        Review r1 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 1L).orElseThrow();

        // Unauthorized submission
        assertThatThrownBy(() -> reviewService.submitReview(r1.getReviewId(), 2L,
                SubmitReviewRequest.builder().overallRating(5).build()))
                .isInstanceOf(ForbiddenActionException.class);

        // Ineligible skill rating
        assertThatThrownBy(() -> reviewService.submitReview(r1.getReviewId(), 1L,
                SubmitReviewRequest.builder()
                        .overallRating(5)
                        .skillRatings(List.of(new SkillRatingDto(999L, 5)))
                        .build()))
                .isInstanceOf(IllegalArgumentException.class);

        // HTML feedback rejected
        assertThatThrownBy(() -> reviewService.submitReview(r1.getReviewId(), 1L,
                SubmitReviewRequest.builder()
                        .overallRating(5)
                        .feedback("<script>alert(1)</script>")
                        .build()))
                .isInstanceOf(IllegalArgumentException.class);

        // Overdue submission rejected
        UUID overdueExchange = seedExchange(Instant.now().minus(6, ChronoUnit.DAYS));
        Review overdueReview = reviewRepository.findByExchangeIdAndReviewerId(overdueExchange, 1L).orElseThrow();
        assertThatThrownBy(() -> reviewService.submitReview(overdueReview.getReviewId(), 1L,
                SubmitReviewRequest.builder().overallRating(4).build()))
                .isInstanceOf(InvalidReviewStateException.class);
    }

    @Test
    void expiryPublishesOneSubmittedAndExpiresOtherOrExpiresBoth() {
        UUID singleSubmitExchange = seedExchange(Instant.now());
        Review r1 = reviewRepository.findByExchangeIdAndReviewerId(singleSubmitExchange, 1L).orElseThrow();
        Review r2 = reviewRepository.findByExchangeIdAndReviewerId(singleSubmitExchange, 2L).orElseThrow();

        reviewService.submitReview(r1.getReviewId(), 1L,
                SubmitReviewRequest.builder().overallRating(4).build());

        // Move deadline into the past and process overdue exchange
        Instant pastDeadline = Instant.now().minus(1, ChronoUnit.MINUTES);
        r1 = reviewRepository.findById(r1.getReviewId()).orElseThrow();
        r2 = reviewRepository.findById(r2.getReviewId()).orElseThrow();
        r1.setDeadlineAt(pastDeadline);
        r2.setDeadlineAt(pastDeadline);
        reviewRepository.saveAll(List.of(r1, r2));

        reviewExpiryService.processOverdueExchange(singleSubmitExchange);

        assertThat(reviewRepository.findById(r1.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.PUBLISHED);
        assertThat(reviewRepository.findById(r2.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.EXPIRED);
        assertThat(reviewService.getUserRatingAggregate(2L).getTotalReviews()).isEqualTo(1L);

        // Neither submitted
        UUID neitherExchange = seedExchange(Instant.now().minus(6, ChronoUnit.DAYS));
        reviewExpiryService.processOverdueExchange(neitherExchange);
        assertThat(reviewRepository.findByExchangeId(neitherExchange))
                .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(ReviewStatus.EXPIRED));
    }

    @Test
    void moderationUpdatesStatusAuditAndAggregatesCorrectly() {
        UUID exchangeId = seedExchange(Instant.now());
        Review r1 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 1L).orElseThrow();
        Review r2 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 2L).orElseThrow();

        reviewService.submitReview(r1.getReviewId(), 1L,
                SubmitReviewRequest.builder()
                        .overallRating(5)
                        .skillRatings(List.of(new SkillRatingDto(100L, 5)))
                        .build());
        reviewService.submitReview(r2.getReviewId(), 2L,
                SubmitReviewRequest.builder().overallRating(4).build());

        // Hide -> aggregate becomes 0 / null and excluded from public listing
        moderationService.hideReview(r1.getReviewId(), 99L, new ModerationRequest("Spam check"));
        UserRatingAggregateDto hiddenAgg = reviewService.getUserRatingAggregate(2L);
        assertThat(hiddenAgg.getTotalReviews()).isZero();
        assertThat(hiddenAgg.getAverageRating()).isNull();
        assertThat(reviewService.getPublicUserReviews(2L, PageRequest.of(0, 10)).getTotalElements()).isZero();

        // Restore -> aggregate returns
        moderationService.restoreReview(r1.getReviewId(), 99L, new ModerationRequest("Cleared"));
        assertThat(reviewService.getUserRatingAggregate(2L).getTotalReviews()).isEqualTo(1L);
        assertThat(reviewService.getSkillRatingAggregate(100L).getTotalRatings()).isEqualTo(1L);

        // Hide then remove -> does not double-subtract, and REMOVED is terminal
        moderationService.hideReview(r1.getReviewId(), 99L, new ModerationRequest("Re-checking"));
        moderationService.removeReview(r1.getReviewId(), 99L, new ModerationRequest("Policy violation"));
        assertThat(reviewRepository.findById(r1.getReviewId()).orElseThrow().getStatus())
                .isEqualTo(ReviewStatus.REMOVED);
        assertThat(reviewService.getUserRatingAggregate(2L).getTotalReviews()).isZero();

        assertThatThrownBy(() -> moderationService.restoreReview(
                r1.getReviewId(), 99L, new ModerationRequest("Attempt restore")))
                .isInstanceOf(InvalidReviewStateException.class);

        assertThat(auditRepository.findByReview_ReviewIdOrderByCreatedAtDesc(r1.getReviewId()))
                .extracting(a -> a.getAction())
                .containsExactly(
                        ModerationAction.REMOVE,
                        ModerationAction.HIDE,
                        ModerationAction.RESTORE,
                        ModerationAction.HIDE);
    }
}
