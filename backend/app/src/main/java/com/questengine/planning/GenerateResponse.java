package com.questengine.planning;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * One of the two.
 *
 * @param jobId     the job to follow, whose preview is there at once if the plan came from the shared cache
 * @param roadmapId the catalog's roadmap for this topic. Nothing was stored: the user starts it as it is, or asks again
 *                  and declines it
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record GenerateResponse(UUID jobId, UUID roadmapId) {
}
