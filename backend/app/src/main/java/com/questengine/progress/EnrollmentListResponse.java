package com.questengine.progress;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;

/** One page of the caller's enrollments, newest start first. */
record EnrollmentListResponse(List<Item> enrollments, int page, boolean hasMore) {

    /** @param title the roadmap's title, also when the roadmap has since been deleted or retired */
    record Item(@JsonUnwrapped Enrollment enrollment, String title) {
    }
}
