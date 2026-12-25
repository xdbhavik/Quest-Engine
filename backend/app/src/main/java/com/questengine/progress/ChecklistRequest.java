package com.questengine.progress;

import jakarta.validation.constraints.NotNull;

/** Whether a checklist item is ticked off. */
record ChecklistRequest(@NotNull Boolean done) {
}
