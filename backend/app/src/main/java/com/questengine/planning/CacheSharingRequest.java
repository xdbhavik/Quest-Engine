package com.questengine.planning;

import jakarta.validation.constraints.NotNull;

/** @param enabled whether plans generated for the user from now on may be shared */
record CacheSharingRequest(@NotNull Boolean enabled) {
}
