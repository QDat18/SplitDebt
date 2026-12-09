package com.splitdebt.api.service.llm;

import com.splitdebt.api.entity.LlmUsageLog;
import com.splitdebt.api.repository.LlmUsageLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class LlmRateLimiter {

    private final LlmUsageLogRepository usageLogRepository;
    private final LlmProperties properties;

    public boolean allowGroupCall(Long groupId) {
        if (groupId == null) return true;
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        long used = usageLogRepository.countByGroupIdAndCreatedAtAfter(groupId, startOfDay);
        return used < properties.getMaxCallsPerGroupPerDay();
    }

    public boolean allowUserReceiptCall(Long userId) {
        if (userId == null) return true;
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        long used = usageLogRepository.countByUserIdAndFeatureAndCreatedAtAfter(userId, "RECEIPT", startOfDay);
        return used < properties.getMaxCallsPerGroupPerDay();
    }

    public void record(
            Long groupId,
            Long userId,
            String feature,
            String model,
            int inputTokens,
            int outputTokens,
            long latencyMs,
            String status
    ) {
        usageLogRepository.save(LlmUsageLog.builder()
                .groupId(groupId)
                .userId(userId)
                .feature(feature)
                .model(model != null ? model : properties.getModel())
                .inputTokens(Math.max(0, inputTokens))
                .outputTokens(Math.max(0, outputTokens))
                .latencyMs(Math.max(0L, latencyMs))
                .status(status)
                .build());
    }
}

