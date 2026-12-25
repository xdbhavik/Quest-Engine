package com.questengine.progress;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class DailyController {

    private final DailyService daily;

    DailyController(DailyService daily) {
        this.daily = daily;
    }

    @GetMapping("/api/me/daily")
    DailyQueue combined() {
        return daily.queue();
    }

    /** The same queue, showing only this enrollment's sessions. */
    @GetMapping("/api/enrollments/{id}/daily")
    DailyQueue ofEnrollment(@PathVariable UUID id) {
        return daily.queue(id);
    }
}
