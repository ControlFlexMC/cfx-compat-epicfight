package com.ifels.cfx.epicfight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuardUseInjectionTest {

    @Test
    void pressWhenGuardActiveAndUseIsUp() {
        GuardUseInjection s = new GuardUseInjection();
        assertEquals(GuardUseInjection.Step.PRESS,
                s.tick(true, true, false, false));
        assertTrue(s.isOwned());
        // Next tick the key is down because we injected it: nothing to do.
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(true, true, true, false));
    }

    @Test
    void releaseWhenGuardEnds() {
        GuardUseInjection s = new GuardUseInjection();
        s.tick(true, true, false, false);
        assertEquals(GuardUseInjection.Step.RELEASE,
                s.tick(false, true, true, false));
        assertFalse(s.isOwned());
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(false, true, false, false));
    }

    @Test
    void borrowsWithoutOwningWhenUseAlreadyHeldExternally() {
        GuardUseInjection s = new GuardUseInjection();
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(true, true, true, true));
        assertFalse(s.isOwned());
        // Guard ends while the external use is still held: must not release it.
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(false, true, true, true));
    }

    @Test
    void externalUseReleasingMidHoldMakesUsOwnTheHold() {
        GuardUseInjection s = new GuardUseInjection();
        // Guard starts while external use is held.
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(true, true, true, true));
        // External use releases (key goes up) while guard is still held: inject.
        assertEquals(GuardUseInjection.Step.PRESS,
                s.tick(true, true, false, false));
        assertTrue(s.isOwned());
        assertEquals(GuardUseInjection.Step.RELEASE,
                s.tick(false, true, true, false));
    }

    @Test
    void reinjectsWhenOwnedKeyIsClearedMidHold() {
        GuardUseInjection s = new GuardUseInjection();
        assertEquals(GuardUseInjection.Step.PRESS,
                s.tick(true, true, false, false));
        // Some other path cleared keyUse.isDown while guard is still held.
        assertEquals(GuardUseInjection.Step.PRESS,
                s.tick(true, true, false, false));
        assertTrue(s.isOwned());
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(true, true, true, false));
    }

    @Test
    void doesNotInjectWhenInjectionIsBlocked() {
        GuardUseInjection s = new GuardUseInjection();
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(true, false, false, false));
        assertFalse(s.isOwned());
    }

    @Test
    void releasesOwnedKeyWhenInjectionBecomesBlocked() {
        GuardUseInjection s = new GuardUseInjection();
        s.tick(true, true, false, false);
        // e.g. a screen opened while the guard button is still held.
        assertEquals(GuardUseInjection.Step.RELEASE,
                s.tick(true, false, true, false));
        assertFalse(s.isOwned());
    }

    @Test
    void doesNotReleaseOwnedKeyWhenBlockedButExternalUseHolds() {
        GuardUseInjection s = new GuardUseInjection();
        s.tick(true, true, false, false);
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(true, false, true, true));
        assertFalse(s.isOwned());
    }

    @Test
    void reopensAfterInjectionUnblocks() {
        GuardUseInjection s = new GuardUseInjection();
        s.tick(true, true, false, false);
        assertEquals(GuardUseInjection.Step.RELEASE,
                s.tick(true, false, true, false));
        assertEquals(GuardUseInjection.Step.PRESS,
                s.tick(true, true, false, false));
        assertTrue(s.isOwned());
    }

    @Test
    void resetForgetsOwnership() {
        GuardUseInjection s = new GuardUseInjection();
        s.tick(true, true, false, false);
        assertTrue(s.isOwned());
        s.reset();
        assertFalse(s.isOwned());
        assertEquals(GuardUseInjection.Step.NONE,
                s.tick(false, true, false, false));
    }
}
