package com.questengine.identity;

import jakarta.validation.constraints.NotNull;

/** @param version the version the user read and accepts */
record AcceptPolicyRequest(@NotNull Integer version) {
}
