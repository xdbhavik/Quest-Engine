package com.questengine.identity;

/**
 * One approved version of the privacy policy and terms (task 2.2.8), as users see it. A person writes and approves the
 * text; nothing in the code knows its wording.
 */
record PolicyText(int version, String text) {
}
