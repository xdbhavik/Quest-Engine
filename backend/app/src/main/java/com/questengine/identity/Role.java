package com.questengine.identity;

enum Role {
    USER, ADMIN,
    /** The one account that owns curated roadmaps. It cannot sign in. */
    SYSTEM
}
