package com.ifels.cfx.epicfight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttackPressControllerTest {

    @Test
    void risingEdgeInBattleMode_triggersOnce() {
        AttackPressController c = new AttackPressController();
        assertTrue(c.beginTick(true, true));
        assertFalse(c.beginTick(true, true));
    }

    @Test
    void risingEdgeOutsideBattleMode_doesNotTrigger() {
        AttackPressController c = new AttackPressController();
        assertFalse(c.beginTick(true, false));
        // Keeping the button held does not start attacking on entering battle mode.
        assertFalse(c.beginTick(true, true));
        assertFalse(c.beginTick(false, true));
        assertTrue(c.beginTick(true, true));
    }

    @Test
    void releaseAndRepressInBattleMode_triggersAgain() {
        AttackPressController c = new AttackPressController();
        assertTrue(c.beginTick(true, true));
        assertFalse(c.beginTick(false, true));
        assertTrue(c.beginTick(true, true));
    }

    @Test
    void reset_forgetsHeldState() {
        AttackPressController c = new AttackPressController();
        assertTrue(c.beginTick(true, true));
        c.reset();
        assertTrue(c.beginTick(true, true));
    }
}
