package com.roadflow.ai;

import com.roadflow.dashboard.DashboardService;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Reads the Gemini settings. With no key the AI buttons simply do not appear. */
@Configuration
public class AiConfig {

    @Bean
    TextModel textModel(@Value("${roadflow.ai.gemini-key:}") String key,
            @Value("${roadflow.ai.model:gemini-3.1-flash-lite}") String model) {
        return new GeminiModel(key, model);
    }

    @Bean
    AiService aiService(TextModel model) {
        return new AiService(model);
    }

    @Bean
    AskService askService(TextModel model, DashboardService dashboard, Clock clock) {
        return new AskService(model, dashboard, clock);
    }

    @Bean
    DraftParser draftParser(TextModel model) {
        return new DraftParser(model);
    }
}
