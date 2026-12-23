package com.ifels.cfx.epicfight;

/**
 * Press-edge gate for the native {@code cfx_compat_epicfight:attack} action.
 *
 * <p>Epic Fight 16.6.5 handles a basic attack as a tap/hold state machine
 * (attack press → release = basic attack, hold = shared-key special skill), so
 * only the press edge of the ControlFlex action should feed Epic Fight's
 * {@code attackKeyPressed}. The action is only effective in battle mode; a
 * button already held while outside battle mode does not start attacking on
 * entering battle mode.</p>
 */
public final class AttackPressController {

    private boolean wasActive = false;

    /**
     * Call once per client tick.
     *
     * @param actionActive ControlFlex reports the attack action held this tick
     * @param battleMode   local player is in Epic Fight battle mode
     * @return true when Epic Fight's attack press handler should run this tick
     */
    public boolean beginTick(boolean actionActive, boolean battleMode) {
        boolean rising = actionActive && !wasActive;
        wasActive = actionActive;
        return rising && battleMode;
    }

    /** Forget the held state (plugin/player/engine unavailable). */
    public void reset() {
        wasActive = false;
    }
}
