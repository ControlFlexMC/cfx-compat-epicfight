package com.ifels.cfx.epicfight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponSkillDispatchTest {

    @Test
    void sharedKey_cfActionActiveOnPress_intercepts() {
        assertTrue(WeaponSkillDispatch.shouldIntercept(true, true, true));
    }

    @Test
    void sharedKey_cfActionInactive_fallsThroughToVanilla() {
        assertFalse(WeaponSkillDispatch.shouldIntercept(true, true, false));
    }

    @Test
    void sharedKey_releaseEvent_fallsThrough() {
        assertFalse(WeaponSkillDispatch.shouldIntercept(true, false, true));
    }

    @Test
    void distinctKey_fallsThroughToEpicFightOwnSeparateKeyPath() {
        assertFalse(WeaponSkillDispatch.shouldIntercept(false, true, true));
    }
}
