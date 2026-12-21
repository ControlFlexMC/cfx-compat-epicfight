package com.ifels.cfx.epicfight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BattleModeTrackerTest {

    @Test
    void firstUpdate_falseMode_isPushed() {
        BattleModeTracker tracker = new BattleModeTracker();
        assertTrue(tracker.update(false));
    }

    @Test
    void firstUpdate_trueMode_isPushed() {
        BattleModeTracker tracker = new BattleModeTracker();
        assertTrue(tracker.update(true));
    }

    @Test
    void repeatedSameValue_isNotPushedAgain() {
        BattleModeTracker tracker = new BattleModeTracker();
        assertTrue(tracker.update(false));
        assertFalse(tracker.update(false));
        assertFalse(tracker.update(false));
    }

    @Test
    void togglingMode_isPushedOnEveryChange() {
        BattleModeTracker tracker = new BattleModeTracker();
        assertTrue(tracker.update(false));
        assertTrue(tracker.update(true));
        assertFalse(tracker.update(true));
        assertTrue(tracker.update(false));
        assertTrue(tracker.update(true));
    }
}
