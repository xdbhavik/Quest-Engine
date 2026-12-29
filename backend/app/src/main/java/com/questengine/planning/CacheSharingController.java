package com.questengine.planning;

import com.questengine.identity.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's choice to share generated plans. {@code GET /api/me} shows it. */
@RestController
@RequestMapping("/api/me/cache-sharing")
class CacheSharingController {

    private final CacheSharing sharing;
    private final CurrentUser currentUser;

    CacheSharingController(CacheSharing sharing, CurrentUser currentUser) {
        this.sharing = sharing;
        this.currentUser = currentUser;
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void choose(@Valid @RequestBody CacheSharingRequest body) {
        if (body.enabled()) {
            sharing.optIn(currentUser.id());
        } else {
            sharing.optOut(currentUser.id());
        }
    }
}
