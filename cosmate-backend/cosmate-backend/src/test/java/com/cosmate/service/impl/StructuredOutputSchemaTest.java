package com.cosmate.service.impl;

import com.cosmate.configuration.AiKnowledgeBase;
import com.cosmate.configuration.AiModelRouter;
import com.cosmate.repository.*;
import com.cosmate.service.FirebaseStorageService;
import com.cosmate.service.NotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class StructuredOutputSchemaTest {

    @Mock private CostumeImageRepository costumeImageRepository;
    @Mock private RestTemplate restTemplate;
    @Mock private CostumeRepository costumeRepository;
    @Mock private AiKnowledgeBase aiKnowledgeBase;
    @Mock private PoseScoreRepository poseScoreRepository;
    @Mock private FirebaseStorageService firebaseStorageService;
    @Mock private NotificationService notificationService;
    @Mock private OrderDetailRepository orderDetailRepository;
    @Mock private ProviderRepository providerRepository;
    @Mock private PoseFeedbackRepository poseFeedbackRepository;
    @Mock private SystemConfigRepository systemConfigRepository;
    @Mock private UserRepository userRepository;
    @Mock private StyleSurveyRepository styleSurveyRepository;
    @Mock private AiModelRouter aiModelRouter;
    @Mock private ReviewRepository reviewRepository;
    @Mock private TransactionTemplate transactionTemplate;

    private AIServiceImpl aiService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        aiService = new AIServiceImpl(
                costumeImageRepository, objectMapper, restTemplate, costumeRepository,
                aiKnowledgeBase, poseScoreRepository, firebaseStorageService, notificationService,
                orderDetailRepository, providerRepository, poseFeedbackRepository, systemConfigRepository,
                userRepository, styleSurveyRepository, aiModelRouter, reviewRepository, transactionTemplate
        );
    }

    @Test
    void attachesResponseMimeTypeAndPoseScoringSchema() {
        ObjectNode body = objectMapper.createObjectNode();
        aiService.attachStructuredOutputConfig(body, aiService.buildPoseScoringSchema());

        assertTrue(body.has("generationConfig"));
        assertEquals("application/json", body.path("generationConfig").path("responseMimeType").asText());
        assertEquals("OBJECT", body.path("generationConfig").path("responseSchema").path("type").asText());
        assertTrue(body.path("generationConfig").path("responseSchema").path("properties").has("wcsCoreScore"));
        assertTrue(body.path("generationConfig").path("responseSchema").path("properties").has("communityDynamicScore"));
    }

    @Test
    void attachesModerationAndReviewSchemasWithEnums() {
        ObjectNode modBody = objectMapper.createObjectNode();
        aiService.attachStructuredOutputConfig(modBody, aiService.buildModerationCostumeSchema());
        assertEquals("application/json", modBody.path("generationConfig").path("responseMimeType").asText());
        assertEquals(3, modBody.path("generationConfig").path("responseSchema").path("properties").path("status").path("enum").size());

        ObjectNode revBody = objectMapper.createObjectNode();
        aiService.attachStructuredOutputConfig(revBody, aiService.buildReviewAnalysisSchema());
        assertEquals(3, revBody.path("generationConfig").path("responseSchema").path("properties").path("sentiment").path("enum").size());
    }

    @Test
    void moderationParserHandlesStructuredJsonMarkdownFallbackAndInvalidValues() {
        Set<String> allowed = Set.of("SAFE", "UNSAFE_VIOLATION", "UNSAFE_IRRELEVANT");

        assertEquals("SAFE", aiService.parseModerationStatus("{\"status\": \"SAFE\"}", allowed, "UNSAFE_IRRELEVANT"));
        assertEquals("UNSAFE_VIOLATION", aiService.parseModerationStatus("```json\n{\"status\": \"UNSAFE_VIOLATION\"}\n```", allowed, "UNSAFE_IRRELEVANT"));
        assertEquals("SAFE", aiService.parseModerationStatus("SAFE", allowed, "UNSAFE_IRRELEVANT"));
        assertEquals("UNSAFE_IRRELEVANT", aiService.parseModerationStatus("{\"status\": \"HACKED_BY_USER\"}", allowed, "UNSAFE_IRRELEVANT"));
        assertEquals("UNSAFE_IRRELEVANT", aiService.parseModerationStatus("", allowed, "UNSAFE_IRRELEVANT"));
    }
}
