package com.siraj.pr_review_agent.review;

import com.google.genai.errors.ApiException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;

/** {@link ReviewModel} backed by Gemini through Spring AI's ChatClient. */
@Component
public class GeminiReviewModel implements ReviewModel {

    private final ChatClient chatClient;

    public GeminiReviewModel(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @Override
    public Result review(String systemPrompt, String userPrompt, Object tools) {
        ResponseEntity<ChatResponse, ReviewReport> response;
        try {
            response = chatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .tools(tools)
                    .call()
                    .responseEntity(ReviewReport.class);
        } catch (RuntimeException e) {
            throw new ModelFailureException(describe(e), e);
        }

        ReviewReport report = response.entity();
        if (report == null) {
            throw new ModelFailureException("The model returned an empty review", null);
        }
        return new Result(report, totalTokens(response.response()));
    }

    private static long totalTokens(ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return 0;
        }
        Usage usage = response.getMetadata().getUsage();
        Integer total = usage == null ? null : usage.getTotalTokens();
        return total == null ? 0 : total;
    }

    /**
     * Spring AI wraps Gemini API errors (bad key, quota, unknown model) in a plain
     * RuntimeException; dig out the real reason.
     */
    private static String describe(RuntimeException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ApiException api) {
                String first = String.valueOf(api.getMessage()).lines().findFirst().orElse("unknown error");
                return "Gemini API error: " + first;
            }
        }
        return "The model call failed: " + e.getMessage();
    }
}
