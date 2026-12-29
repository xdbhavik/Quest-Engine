/**
 * Owns planning jobs, the shared plan cache, model calls, safety review and proposals. First built in Phase 2: a job is
 * submitted once per request key, reserving a unit of the user's allowance, then claimed under a lease and run by the
 * handler of its kind. Each attempt has a usage row. The cache takes only requests and plans that were screened.
 */
package com.questengine.planning;
