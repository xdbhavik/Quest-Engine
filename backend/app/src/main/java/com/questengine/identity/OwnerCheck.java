package com.questengine.identity;

import com.questengine.shared.error.ApiException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * The one owner check. Every write to something a user owns goes through it, and so do reads of private items. Someone
 * else's item gets the same answer as a missing one, so nobody can learn which IDs exist. Administrators get no bypass.
 */
@Component
public class OwnerCheck {

    private static final String NOT_FOUND = "The requested resource was not found.";

    private final CurrentUser currentUser;

    OwnerCheck(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    /**
     * Returns the item if the signed-in user owns it.
     *
     * @param item    what was looked up, empty if there is no such item
     * @param ownerId how to read the owner of an item
     * @throws ApiException a 404, whether the item is missing or belongs to someone else
     */
    public <T> T require(Optional<T> item, Function<? super T, UUID> ownerId) {
        UUID user = currentUser.id();
        return item.filter(found -> user.equals(ownerId.apply(found)))
                .orElseThrow(() -> ApiException.notFound(NOT_FOUND));
    }
}
