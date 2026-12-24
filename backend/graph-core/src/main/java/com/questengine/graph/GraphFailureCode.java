package com.questengine.graph;

/** Why a graph was refused. Failures are reported in the order of these constants. */
public enum GraphFailureCode {
    CYCLE,
    /** No required goal is a final node. The keys are the final nodes that could be marked. */
    NO_TERMINAL_GOAL,
    /** These nodes lead to no final required goal. */
    NO_PATH_TO_GOAL,
    /** A link to or from a node that does not exist. The keys are its two ends. */
    MISSING_ENDPOINT,
    /** The same link more than once. The keys are its two ends. */
    DUPLICATE_EDGE,
    SELF_EDGE,
    DUPLICATE_NODE_KEY,
    /** A node asks for anything other than all of its prerequisites. */
    UNSUPPORTED_PREREQUISITE_MODE,
    TOO_MANY_NODES,
    TOO_MANY_EDGES
}
