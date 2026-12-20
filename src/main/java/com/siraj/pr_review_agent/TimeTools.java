package com.siraj.pr_review_agent;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

@Component
public class TimeTools {

    private static final Logger log = LoggerFactory.getLogger(TimeTools.class);
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    @Tool(description = "Get the current date and time in India, including the UTC offset.")
    public String getCurrentTime() {
        String time = OffsetDateTime.now(INDIA)
                .truncatedTo(ChronoUnit.SECONDS)
                .toString();

        log.info("getCurrentTime called, returning {}", time);
        return time;
    }
}