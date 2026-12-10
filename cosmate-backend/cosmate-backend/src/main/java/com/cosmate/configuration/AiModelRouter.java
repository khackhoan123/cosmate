package com.cosmate.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AiModelRouter {

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/";

    @Value("${gemini.model.embedding.primary:models/gemini-embedding-2-preview}")
    private String embeddingPrimaryModel = "models/gemini-embedding-2-preview";

    @Value("${gemini.model.embedding.backup:models/gemini-embedding-001}")
    private String embeddingBackupModel = "models/gemini-embedding-001";

    @Value("${gemini.model.fast.primary:models/gemini-3.5-flash-lite}")
    private String fastPrimaryModel = "models/gemini-3.5-flash-lite";

    @Value("${gemini.model.fast.backup:models/gemini-3.1-flash-lite}")
    private String fastBackupModel = "models/gemini-3.1-flash-lite";

    @Value("${gemini.model.reasoning.primary:models/gemini-3.8-flash}")
    private String reasoningPrimaryModel = "models/gemini-3.8-flash";

    @Value("${gemini.model.reasoning.backup:models/gemini-3.6-flash}")
    private String reasoningBackupModel = "models/gemini-3.6-flash";

    public String getEmbeddingModelName(boolean isBackup) {
        return isBackup ? embeddingBackupModel : embeddingPrimaryModel;
    }

    public String getFastModelName(boolean isBackup) {
        return isBackup ? fastBackupModel : fastPrimaryModel;
    }

    public String getReasoningModelName(boolean isBackup) {
        return isBackup ? reasoningBackupModel : reasoningPrimaryModel;
    }

    public String buildUrl(String modelName, String action) {
        return BASE_URL + modelName + ":" + action;
    }
}
