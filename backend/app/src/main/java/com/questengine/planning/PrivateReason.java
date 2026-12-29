package com.questengine.planning;

/** Why something is not shared. It names a rule and never holds any of the text. */
public enum PrivateReason {
    /** The user added constraints in their own words. */
    FREE_TEXT,
    /** Something is missing or not in the expected form. */
    INCOMPLETE,
    TOO_LONG,
    /** Characters the other checks cannot read, such as invisible ones and letters of other scripts. */
    CHARACTERS,
    /** An address, a number to call or a link. */
    CONTACT,
    /** Written about the person who asks. */
    PERSONAL,
    /** About health, or near it. */
    HEALTH,
    /** Not in English, so the health and personal checks cannot read it. */
    LANGUAGE
}
