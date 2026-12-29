package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;

/** How long to leave a busy or failing provider alone before a job's next attempt. */
@Component
class RetryDelays {

    private final List<Duration> delays;
    private final Duration longestAsked;

    RetryDelays(QuestEngineProperties properties) {
        this.delays = properties.jobs().retryDelays();
        this.longestAsked = properties.jobs().retryAfterMax();
    }

    /**
     * @param attempt the one that failed, from 1
     * @param asked   what the provider asked for, or null. It can make the wait longer, up to a limit, and not shorter
     */
    Duration after(int attempt, Duration asked) {
        Duration delay = delays.get(Math.min(attempt, delays.size()) - 1);
        if (asked == null) {
            return delay;
        }
        Duration allowed = asked.compareTo(longestAsked) < 0 ? asked : longestAsked;
        return allowed.compareTo(delay) > 0 ? allowed : delay;
    }
}
