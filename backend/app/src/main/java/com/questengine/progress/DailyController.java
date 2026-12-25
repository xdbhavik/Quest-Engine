package com.questengine.progress;

import org.springframework.web.bind.annotation.GetMapping;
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
}
