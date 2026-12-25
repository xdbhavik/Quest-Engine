package com.questengine.progress;

import java.util.UUID;

/** Where a checklist item and its enrollment stand after setting the item. */
record ChecklistChange(UUID itemKey, UUID nodeKey, boolean done, long progressRevision) {
}
