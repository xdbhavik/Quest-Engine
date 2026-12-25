package com.questengine.progress;

import com.questengine.blueprint.VersionView;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The minutes of work left in a node, and the minutes of it already done today. Neither plan records time spent, so both
 * come from the pinned estimates.
 */
final class WorkMinutes {

    private WorkMinutes() {
    }

    /**
     * The node's estimate less its ticked items, but at least 1: a node is not finished until it is completed. Nodes
     * completed or credited take no time and are not passed here.
     *
     * @param ticked the keys of the items ticked off now
     */
    static int remaining(VersionView.NodeView node, Set<UUID> ticked) {
        long done = node.checklist().stream()
                .filter(item -> ticked.contains(item.key()))
                .mapToLong(VersionView.ChecklistView::estimatedMinutes)
                .sum();
        return (int) Math.max(1, node.estimatedMinutes() - done);
    }

    /** An item that was ticked off at some time, with the local date it first was. */
    record CountedItem(LocalDate countedOn, int minutes) {
    }

    /**
     * @param countedOn the local date the node was first completed, or null if it never was
     * @param items     the items of the node that were ever ticked off
     */
    record Counted(int estimatedMinutes, LocalDate countedOn, List<CountedItem> items) {
    }

    /**
     * A node and its items are one piece of work, worth the node's estimate at most. Items take their part of it on the
     * day they are first ticked off, and completing the node takes the rest on that day. Unticking and reopening keep
     * those dates, so they give nothing back.
     */
    static long spent(Counted node, LocalDate today) {
        long earlier = 0;
        long ticked = 0;
        for (CountedItem item : node.items()) {
            if (item.countedOn().isBefore(today)) {
                earlier += item.minutes();
            } else if (item.countedOn().equals(today)) {
                ticked += item.minutes();
            }
        }
        long rest = Math.max(0, node.estimatedMinutes() - earlier);
        if (node.countedOn() == null) {
            return Math.min(ticked, rest);
        }
        return node.countedOn().equals(today) ? rest : 0;
    }
}
