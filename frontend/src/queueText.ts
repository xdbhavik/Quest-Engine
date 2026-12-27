import type { DailyQueue } from './api'

/** Why a queue has nothing in it, in words. */
export const emptyMessages: Record<NonNullable<DailyQueue['emptyReason']>, string> = {
  NO_ELIGIBLE_WORK: 'There is no work waiting for you.',
  BUDGET_SPENT: "Today's minutes are used up. Come back tomorrow.",
  NOT_IN_TODAYS_QUEUE: "Other work takes today's remaining minutes, so nothing from this quest is queued.",
}
