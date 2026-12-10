package com.cosmate.service.impl;

import com.cosmate.configuration.AiKnowledgeBase;
import com.cosmate.configuration.AiModelRouter;
import com.cosmate.entity.PoseFeedback;
import com.cosmate.entity.SystemConfig;
import com.cosmate.entity.User;
import com.cosmate.repository.*;
import com.cosmate.service.AIService;
import com.cosmate.service.FirebaseStorageService;
import com.cosmate.service.NotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ControlledRagHitlTest {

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
        aiService = new AIServiceImpl(
                costumeImageRepository, objectMapper, restTemplate, costumeRepository,
                aiKnowledgeBase, poseScoreRepository, firebaseStorageService, notificationService,
                orderDetailRepository, providerRepository, poseFeedbackRepository, systemConfigRepository,
                userRepository, styleSurveyRepository, aiModelRouter, reviewRepository, transactionTemplate
        );
        ReflectionTestUtils.setField(aiService, "selfProxy", selfProxy);
    }

    @Test
    @SuppressWarnings("unchecked")
    void scheduledSynthesisWritesOnlyToPendingKeyNeverLiveDynamicRules() throws Exception {
        User u = new User();
        u.setId(7);
        PoseFeedback fb = PoseFeedback.builder().id(101).user(u).feedbackText("Check sword angle").status("PENDING").build();

        when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });
        doAnswer(inv -> {
            Consumer<?> c = inv.getArgument(0);
            c.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        when(poseFeedbackRepository.findByStatus("PENDING")).thenReturn(List.of(fb));
        when(poseFeedbackRepository.findAllById(List.of(101))).thenReturn(List.of(fb));
        when(aiKnowledgeBase.getPromptAnalyzeFeedback()).thenReturn("Analyze {feedback}");
        when(systemConfigRepository.findById(AIServiceImpl.PENDING_DYNAMIC_POSE_RULES_KEY)).thenReturn(Optional.empty());

        ObjectNode geminiResp = objectMapper.createObjectNode();
        geminiResp.putArray("candidates")
                .addObject().putObject("content").putArray("parts")
                .addObject().put("text", "{\"valid_feedbacks\": 1, \"supplementary_rules\": \"Add +5 for accurate sword angle\"}");
        when(selfProxy.callGeminiGenerateContent(any(ObjectNode.class), eq(true))).thenReturn(geminiResp);

        aiService.analyzeAndApplyPoseFeedbacks();

        ArgumentCaptor<SystemConfig> configCaptor = ArgumentCaptor.forClass(SystemConfig.class);
        verify(systemConfigRepository, times(1)).save(configCaptor.capture());
        SystemConfig saved = configCaptor.getValue();

        assertEquals(AIServiceImpl.PENDING_DYNAMIC_POSE_RULES_KEY, saved.getConfigKey(),
                "Scheduled job MUST write only to PENDING_DYNAMIC_POSE_RULES");
        assertNotEquals(AIServiceImpl.DYNAMIC_POSE_RULES_KEY, saved.getConfigKey());
        assertEquals("Add +5 for accurate sword angle", saved.getConfigValue());
        assertEquals("PROCESSED", fb.getStatus());
    }

    @Test
    void adminApprovePromotesPendingToLiveAndRefreshesCache() {
        SystemConfig pending = SystemConfig.builder()
                .configKey(AIServiceImpl.PENDING_DYNAMIC_POSE_RULES_KEY)
                .configValue("Candidate rule v2")
                .build();
        SystemConfig active = SystemConfig.builder()
                .configKey(AIServiceImpl.DYNAMIC_POSE_RULES_KEY)
                .configValue("Old rule v1")
                .build();

        when(systemConfigRepository.findById(AIServiceImpl.PENDING_DYNAMIC_POSE_RULES_KEY)).thenReturn(Optional.of(pending));
        when(systemConfigRepository.findById(AIServiceImpl.DYNAMIC_POSE_RULES_KEY)).thenReturn(Optional.of(active));

        Map<String, Object> res = aiService.approvePendingPoseRules();

        assertEquals("APPROVED", res.get("status"));
        assertEquals("Candidate rule v2", active.getConfigValue());
        assertEquals("", pending.getConfigValue());
        verify(aiKnowledgeBase, times(1)).loadKnowledgeBase();
    }

    @Test
    void adminRejectDiscardsPendingWithoutTouchingLiveRules() {
        SystemConfig pending = SystemConfig.builder()
                .configKey(AIServiceImpl.PENDING_DYNAMIC_POSE_RULES_KEY)
                .configValue("Poisoned rule")
                .build();
        when(systemConfigRepository.findById(AIServiceImpl.PENDING_DYNAMIC_POSE_RULES_KEY)).thenReturn(Optional.of(pending));

        Map<String, Object> res = aiService.rejectPendingPoseRules();

        assertEquals("REJECTED", res.get("status"));
        assertEquals("", pending.getConfigValue());
        verify(systemConfigRepository, never()).findById(AIServiceImpl.DYNAMIC_POSE_RULES_KEY);
        verify(aiKnowledgeBase, never()).loadKnowledgeBase();
    }

    @Test
    void java5050ClampingBlocksOutOfBoundsLlmScores() throws Exception {
        // LLM drifts and tries to award 95 community points + 10 WCS points
        JsonNode drifted = objectMapper.readTree("{\"wcsCoreScore\": 10, \"communityDynamicScore\": 95, \"score\": 105}");
        assertEquals(60, aiService.computeClampedPoseScore(drifted),
                "Community score must be clamped to 50 max -> 10 + 50 = 60");

        // Negative values must clamp to 0
        JsonNode negative = objectMapper.readTree("{\"wcsCoreScore\": -20, \"communityDynamicScore\": -10}");
        assertEquals(0, aiService.computeClampedPoseScore(negative));

        // Both exceeding 50 must clamp to 50 + 50 = 100
        JsonNode overflow = objectMapper.readTree("{\"wcsCoreScore\": 80, \"communityDynamicScore\": 90}");
        assertEquals(100, aiService.computeClampedPoseScore(overflow));
    }
}
