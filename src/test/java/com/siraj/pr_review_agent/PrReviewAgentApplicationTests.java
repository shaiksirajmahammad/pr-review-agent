package com.siraj.pr_review_agent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
		"spring.ai.google.genai.api-key=test-key",
		"github.token=test-token"
})
class PrReviewAgentApplicationTests {

	@Test
	void contextLoads() {
	}

}
