package com.ifels.cfx.epicfight;

import com.ifels.cfx.epicfight.CameraTurnDecision.Action;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CameraTurnDecisionTest {

    @Test
    void freePlayer_passesThrough() {
        assertEquals(Action.PASS_THROUGH,
                CameraTurnDecision.decide(false, false));
    }

    @Test
    void turningLocked_rotatesCamera() {
        assertEquals(Action.ROTATE_CAMERA,
                CameraTurnDecision.decide(true, false));
    }

    @Test
    void turningLockedWhileRidingJumpable_passesThrough() {
        assertEquals(Action.PASS_THROUGH,
                CameraTurnDecision.decide(true, true));
    }

    @Test
    void effectivePitch_invertsOnlyWhenInvertY() {
        assertEquals(12.5f, CameraTurnDecision.effectivePitch(12.5f, false));
        assertEquals(-12.5f, CameraTurnDecision.effectivePitch(12.5f, true));
    }
}
