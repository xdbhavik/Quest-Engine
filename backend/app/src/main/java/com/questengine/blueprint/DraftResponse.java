package com.questengine.blueprint;

import java.util.Map;
import java.util.UUID;

/** The version that was saved, and the key given to each new node by the label the client used. */
record DraftResponse(VersionView version, Map<String, UUID> assignedKeys) {
}
