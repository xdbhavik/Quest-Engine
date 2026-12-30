package com.questengine.planning;

/** A preview was accepted, rejected or deleted because its time was up. */
record PreviewDecided(PlanOrigin origin, PreviewState decision) {
}
