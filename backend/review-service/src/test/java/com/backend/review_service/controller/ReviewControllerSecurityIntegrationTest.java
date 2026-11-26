package com.backend.review_service.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.backend.review_service.entity.Review;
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
import com.backend.review_service.service.SessionCompletionService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ReviewControllerSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionCompletionService sessionCompletionService;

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
    private OutboxPublishAttemptRepository attemptRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ConsumerInboxEventRepository inboxRepository;

    @Value("${jwt.secret}")
    private String jwtSecret;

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

    private UUID seedExchange() {
        UUID exchangeId = UUID.randomUUID();
        sessionCompletionService.processSessionCompleted(SessionCompletedEvent.builder()
                .eventId(UUID.randomUUID())
                .exchangeId(exchangeId)
                .completedAt(Instant.now())
                .participantIds(List.of(101L, 202L))
                .teachingResponsibilities(List.of(
                        SessionCompletedEvent.TeachingResponsibility.builder()
                                .teacherId(202L)
                                .skillIds(List.of(55L))
                                .build()))
                .build());
        return exchangeId;
    }

    private String createHs512Token(Long userId, String role) throws Exception {
        String headerJson = "{\"alg\":\"HS512\",\"typ\":\"JWT\"}";
        long nowSec = Instant.now().getEpochSecond();
        String userIdPart = userId != null ? "\"userId\":" + userId + "," : "";
        String rolePart = role != null ? "\"role\":\"" + role + "\"," : "";
        String payloadJson = "{"
                + "\"sub\":\"user@skillswap.test\","
                + userIdPart
                + rolePart
                + "\"iat\":" + nowSec + ","
                + "\"exp\":" + (nowSec + 3600)
                + "}";

        Base64.Encoder urlEncoder = Base64.getUrlEncoder().withoutPadding();
        String signingInput = urlEncoder.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + urlEncoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));

        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        String signature = urlEncoder.encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
        return signingInput + "." + signature;
    }

    @Test
    void enforcesAuthenticationAndPublicAccessRules() throws Exception {
        mockMvc.perform(get("/api/reviews/me/pending"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/users/202/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));

        mockMvc.perform(get("/api/users/202/rating"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalReviews", is(0)))
                .andExpect(jsonPath("$.averageRating", nullValue()));

        mockMvc.perform(get("/api/skills/55/rating"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRatings", is(0)))
                .andExpect(jsonPath("$.averageRating", nullValue()));

        String missingUserIdToken = createHs512Token(null, "USER");
        mockMvc.perform(get("/api/reviews/me/pending")
                        .header("Authorization", "Bearer " + missingUserIdToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void supportsFullHttpReviewFlowValidationAndAdminModeration() throws Exception {
        UUID exchangeId = seedExchange();
        Review r1 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 101L).orElseThrow();
        Review r2 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 202L).orElseThrow();

        String user101Token = createHs512Token(101L, "USER");
        String user202Token = createHs512Token(202L, "USER");
        String adminToken = createHs512Token(999L, "ADMIN");

        // User 101 sees 1 pending review
        mockMvc.perform(get("/api/reviews/me/pending")
                        .header("Authorization", "Bearer " + user101Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].reviewId", is(r1.getReviewId().toString())))
                .andExpect(jsonPath("$.content[0].eligibleSkillIds", hasSize(1)));

        // Validation error (overallRating = 6 -> 400)
        mockMvc.perform(post("/api/reviews/" + r1.getReviewId() + "/submit")
                        .header("Authorization", "Bearer " + user101Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallRating\":6,\"feedback\":\"Too high\"}"))
                .andExpect(status().isBadRequest());

        // Not found -> 404
        mockMvc.perform(get("/api/reviews/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + user101Token))
                .andExpect(status().isNotFound());

        // User 101 edits draft and submits
        mockMvc.perform(patch("/api/reviews/" + r1.getReviewId())
                        .header("Authorization", "Bearer " + user101Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"feedback\":\"Draft notes\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING")));

        mockMvc.perform(post("/api/reviews/" + r1.getReviewId() + "/submit")
                        .header("Authorization", "Bearer " + user101Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallRating\":5,\"feedback\":\"Awesome mentor\",\"skillRatings\":[{\"skillId\":55,\"rating\":4}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("SUBMITTED")));

        // User 202 cannot view User 101's unpublished SUBMITTED review -> 403
        mockMvc.perform(get("/api/reviews/" + r1.getReviewId())
                        .header("Authorization", "Bearer " + user202Token))
                .andExpect(status().isForbidden());

        // User 202 submits -> both publish immediately
        mockMvc.perform(post("/api/reviews/" + r2.getReviewId() + "/submit")
                        .header("Authorization", "Bearer " + user202Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallRating\":4,\"feedback\":\"Great learner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PUBLISHED")));

        // Public endpoints reflect published review and aggregates
        mockMvc.perform(get("/api/users/202/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].overallRating", is(5)));

        mockMvc.perform(get("/api/users/202/rating"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalReviews", is(1)))
                .andExpect(jsonPath("$.averageRating", is(5.0)));

        mockMvc.perform(get("/api/skills/55/rating"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRatings", is(1)))
                .andExpect(jsonPath("$.averageRating", is(4.0)));

        // Non-admin cannot moderate -> 403
        mockMvc.perform(post("/api/admin/reviews/" + r1.getReviewId() + "/hide")
                        .header("Authorization", "Bearer " + user101Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Not admin\"}"))
                .andExpect(status().isForbidden());

        // Admin hides, restores, then removes
        mockMvc.perform(post("/api/admin/reviews/" + r1.getReviewId() + "/hide")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Policy check\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("HIDDEN")));

        mockMvc.perform(post("/api/admin/reviews/" + r1.getReviewId() + "/restore")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PUBLISHED")));

        mockMvc.perform(post("/api/admin/reviews/" + r1.getReviewId() + "/remove")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Confirmed violation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("REMOVED")));

        // Restoring terminal REMOVED review -> 409 Conflict
        mockMvc.perform(post("/api/admin/reviews/" + r1.getReviewId() + "/restore")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Should fail\"}"))
                .andExpect(status().isConflict());
    }
}
