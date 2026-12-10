package com.cosmate.controller;

import com.cosmate.dto.response.ApiResponse;
import com.cosmate.service.AIService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Admin-only Human-in-the-Loop (HITL) approval endpoints for Controlled RAG pose rules.
 */
@RestController
@RequestMapping("/api/ai/pose-rules")
@RequiredArgsConstructor
public class AiPoseRulesAdminController {

    private final AIService aiService;

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPERADMIN')")
    public ApiResponse<Map<String, Object>> getPendingPoseRules() {
        return ApiResponse.<Map<String, Object>>builder()
                .result(aiService.getPendingPoseRules())
                .message("Fetched active and pending dynamic pose rules successfully")
                .build();
    }

    @PostMapping("/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPERADMIN')")
    public ApiResponse<Map<String, Object>> approvePendingPoseRules() {
        return ApiResponse.<Map<String, Object>>builder()
                .result(aiService.approvePendingPoseRules())
                .message("Approved pending dynamic pose rules and refreshed AI Knowledge Base")
                .build();
    }

    @PostMapping("/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPERADMIN')")
    public ApiResponse<Map<String, Object>> rejectPendingPoseRules() {
        return ApiResponse.<Map<String, Object>>builder()
                .result(aiService.rejectPendingPoseRules())
                .message("Rejected and cleared pending dynamic pose rules")
                .build();
    }
}
