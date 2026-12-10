package com.cosmate.service.impl;

import com.cosmate.configuration.AiKnowledgeBase;
import com.cosmate.configuration.AiModelRouter;
import com.cosmate.dto.request.SearchByImageRequest;
import com.cosmate.dto.response.SearchResponse;
import com.cosmate.entity.Costume;
import com.cosmate.repository.*;
import com.cosmate.service.AIService;
import com.cosmate.service.FirebaseStorageService;
import com.cosmate.service.NotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HybridSearchEvalTest {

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
    @Mock private AIService selfProxy;

    private AIServiceImpl aiService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        aiService = spy(new AIServiceImpl(
                costumeImageRepository, objectMapper, restTemplate, costumeRepository,
                aiKnowledgeBase, poseScoreRepository, firebaseStorageService, notificationService,
                orderDetailRepository, providerRepository, poseFeedbackRepository, systemConfigRepository,
                userRepository, styleSurveyRepository, aiModelRouter, reviewRepository, transactionTemplate
        ));
        ReflectionTestUtils.setField(aiService, "selfProxy", selfProxy);
    }

    @Test
    void hybridSearchApplies7030WeightingAndThresholdFilter() {
        // Query text vector = [1.0, 0.0], Query image vector = [0.0, 1.0]
        // Costume A: imageVec=[0.0, 1.0] (sim=1.0), textVec=[1.0, 0.0] (sim=1.0) => 0.7*1.0 + 0.3*1.0 = 1.0
        // Costume B: imageVec=[0.0, 1.0] (sim=1.0), textVec=[0.0, 1.0] (sim=0.0) => 0.7*1.0 + 0.3*0.0 = 0.7
        // Costume C: imageVec=[1.0, 0.0] (sim=0.0), textVec=[1.0, 0.0] (sim=1.0) => 0.7*0.0 + 0.3*1.0 = 0.3 (filtered <= 0.5)
        Costume cA = buildCostume(1, "Perfect Match", "[1.0, 0.0]", "[0.0, 1.0]");
        Costume cB = buildCostume(2, "Image Only Match", "[0.0, 1.0]", "[0.0, 1.0]");
        Costume cC = buildCostume(3, "Below Threshold", "[1.0, 0.0]", "[1.0, 0.0]");

        when(costumeRepository.findAllWithVector()).thenReturn(List.of(cC, cB, cA));
        doReturn("blue kimono").when(aiService).extractFeaturesFromMultipleImages(anyList());
        when(selfProxy.callGeminiGetVector("blue kimono")).thenReturn(List.of(0.0, 1.0));
        when(selfProxy.callGeminiGetVector("raiden")).thenReturn(List.of(1.0, 0.0));
        doNothing().when(selfProxy).consumeTokens(any(), eq(15));

        SearchByImageRequest req = new SearchByImageRequest();
        req.setText("raiden");
        req.setFiles(List.of(new MockMultipartFile("files", "ref.jpg", "image/jpeg", new byte[]{1, 2, 3})));

        List<SearchResponse> results = aiService.searchSimilarCostumes(req);

        assertEquals(2, results.size(), "Costume C (0.3) must be filtered out by > 0.5 threshold");
        assertEquals(1, results.get(0).getCostumeId());
        assertEquals(1.0, results.get(0).getSimilarityScore(), 1e-6);
        assertEquals(2, results.get(1).getCostumeId());
        assertEquals(0.7, results.get(1).getSimilarityScore(), 1e-6);
    }

    @Test
    void hybridSearchEnforcesTop30Cap() {
        List<Costume> many = new ArrayList<>();
        for (int i = 1; i <= 45; i++) {
            many.add(buildCostume(i, "Costume " + i, "[1.0, 0.0]", "[1.0, 0.0]"));
        }
        when(costumeRepository.findAllWithVector()).thenReturn(many);
        when(selfProxy.callGeminiGetVector("anime")).thenReturn(List.of(1.0, 0.0));
        doNothing().when(selfProxy).consumeTokens(any(), eq(15));

        SearchByImageRequest req = new SearchByImageRequest();
        req.setText("anime");

        List<SearchResponse> results = aiService.searchSimilarCostumes(req);
        assertEquals(30, results.size(), "Hybrid search must cap results at top 30");
    }

    @Test
    void fallbackSearchDegradesDeterministicallyToSqlWithLimit10() {
        List<Costume> sqlCostumes = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            sqlCostumes.add(buildCostume(i, "Naruto " + i, null, null));
        }
        when(costumeRepository.findByNameContainingIgnoreCaseAndStatusNot("Naruto", "DELETED"))
                .thenReturn(sqlCostumes);

        List<SearchResponse> fallback = aiService.fallbackSearch("  Naruto  ");
        assertEquals(10, fallback.size(), "Fallback search must cap at 10 results");
        assertTrue(fallback.stream().allMatch(r -> r.getSimilarityScore() == 0.0));
        assertTrue(aiService.fallbackSearch("   ").isEmpty());
    }

    private Costume buildCostume(int id, String name, String textVec, String imgVec) {
        Costume c = new Costume();
        c.setId(id);
        c.setName(name);
        c.setPricePerDay(BigDecimal.valueOf(100000));
        c.setTextVector(textVec);
        c.setImageVector(imgVec);
        c.setImages(Collections.emptyList());
        return c;
    }
}
