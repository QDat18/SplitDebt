package com.splitdebt.api.service.llm;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.llm")
public class LlmProperties {
    private boolean enabled = false;
    private String provider = "deepseek";
    private String model = "deepseek-ai/deepseek-v4.1-flash-1017";
    private String baseUrl = "https://api-sf1.deploy.com/api/v1/chat/completions";
    private String apiKey = "";
    private String reasoningEffort = "low";
    private int timeoutMs = 5000;
    private int maxCallsPerGroupPerDay = 50;
    private int maxTokens = 1024;
    private int maxBotInputChars = 1000;
    private int maxReceiptInputChars = 8000;
}

