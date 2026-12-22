package com.ifels.cfx.epicfight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponSkillPressControllerTest {

    @Test
    void risingEdgeInBattleMode_attemptsImmediately() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
    }

    @Test
    void holdingAfterAttempt_doesNotRetrigger() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(true, false);
        assertFalse(c.beginTick(true, true));
        assertFalse(c.beginTick(true, true));
    }

    @Test
    void risingEdgeOutsideBattleMode_skipsAndDoesNotRetriggerWhileHeld() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertFalse(c.beginTick(true, false));
        assertFalse(c.beginTick(true, false));
        // release and press again inside battle mode
        assertFalse(c.beginTick(false, true));
        assertTrue(c.beginTick(true, true));
    }

    @Test
    void failedAttempt_retriesEightFollowingTicksThenStops() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        int attempts = 0;
        for (int i = 0; i < 11; i++) {
            if (c.beginTick(true, true)) {
                attempts++;
                c.onAttemptResult(false, false);
            }
        }
        // 1 attempt on press + 8 reserve ticks (Epic Fight reserveKey budget)
        assertTrue(attempts == 9, "attempts=" + attempts);
    }

    @Test
    void successDuringRetry_stopsFurtherAttempts() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(false, false);
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(true, false);
        assertFalse(c.beginTick(true, true));
        assertFalse(c.beginTick(true, true));
    }

    @Test
    void canceledAttempt_stopsFurtherAttempts() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(false, false);
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(false, true);
        assertFalse(c.beginTick(true, true));
    }

    @Test
    void pendingRetry_continuesAfterRelease_thenRepressStartsFreshAttempt() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(false, false);
        // Pending reserve retries are not tied to the hold (Epic Fight reserveKey semantics).
        assertTrue(c.beginTick(false, true));
        c.onAttemptResult(false, false);
        // Pressing again is a fresh edge: attempts immediately and resets the budget.
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(true, false);
        assertFalse(c.beginTick(true, true));
    }

    @Test
    void afterSuccess_releaseDoesNotArmRetries() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(true, false);
        assertFalse(c.beginTick(false, true));
        assertFalse(c.beginTick(false, true));
    }

    @Test
    void reset_forgetsEdgeStateAndRetries() {
        WeaponSkillPressController c = new WeaponSkillPressController();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(false, false);
        c.reset();
        assertTrue(c.beginTick(true, true));
        c.onAttemptResult(true, false);
        assertFalse(c.beginTick(true, true));
    }
}
