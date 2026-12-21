package com.ifels.cfx.epicfight;

import com.ifels.cfx.epicfight.CameraTurnDecision.Action;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CameraTurnDecisionTest {

    @Test
    void freePlayer_passesThrough() {
        assertEquals(Action.PASS_THROUGH,
                CameraTurnDecision.decide(false, false, false));
    }

    @Test
    void lockedOnWithoutActionLock_dropsTurn() {
        assertEquals(Action.DROP,
                CameraTurnDecision.decide(false, false, true));
    }

    @Test
    void turningLocked_rotatesCamera() {
        assertEquals(Action.ROTATE_CAMERA,
                CameraTurnDecision.decide(true, false, false));
    }

    @Test
    void turningLockedWhileRidingJumpable_passesThrough() {
        assertEquals(Action.PASS_THROUGH,
                CameraTurnDecision.decide(true, true, false));
    }

    @Test
    void turningLockedWhileRidingJumpableAndLockedOn_dropsTurn() {
        assertEquals(Action.DROP,
                CameraTurnDecision.decide(true, true, true));
    }

    @Test
    void turningLockedAndLockedOn_rotatesCamera_matchesEpicFightBranchOrder() {
        assertEquals(Action.ROTATE_CAMERA,
                CameraTurnDecision.decide(true, false, true));
    }

    @Test
    void effectivePitch_invertsOnlyWhenInvertY() {
        assertEquals(12.5f, CameraTurnDecision.effectivePitch(12.5f, false));
        assertEquals(-12.5f, CameraTurnDecision.effectivePitch(12.5f, true));
    }
}
