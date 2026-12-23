package com.ifels.cfx.epicfight;

/**
 * Press-edge + retry state machine for driving Epic Fight 16.6.5's Weapon
 * Special Skill from a ControlFlex action without broadcasting the shared
 * mouse-button key.
 *
 * <p>Epic Fight's own separate-key path sends an execution request on key press
 * and, when the request is not executable yet, reserves the skill category for
 * {@code reserveCounter} ticks ({@value #RETRY_TICKS}) and retries each tick.
 * This controller mirrors that budget for the bridge-driven path.</p>
 */
public final class WeaponSkillPressController {

    /** Epic Fight's {@code reserveCounter} initial value. */
    public static final int RETRY_TICKS = 8;

    private boolean wasActive = false;
    private int retryBudget = 0;

    /**
     * Call once per client tick.
     *
     * @param actionActive ControlFlex reports the action held this tick
     * @param battleMode   local player is in Epic Fight battle mode
     * @return true when the bridge should issue an execution request this tick
     */
    public boolean beginTick(boolean actionActive, boolean battleMode) {
        boolean rising = actionActive && !wasActive;
        wasActive = actionActive;
        if (rising) {
            retryBudget = 0;
            if (!battleMode) {
                return false;
            }
            // First attempt now; arm the reserve budget for the following ticks in
            // case this attempt is not executable yet (Epic Fight reserveKey behaviour).
            retryBudget = RETRY_TICKS;
            return true;
        }
        if (retryBudget > 0) {
            retryBudget--;
            return true;
        }
        return false;
    }

    /**
     * Resolve the attempt announced by {@link #beginTick(boolean, boolean)}.
     *
     * @param executed the request was accepted (a packet was queued / sent)
     */
    public void onAttemptResult(boolean executed) {
        if (executed) {
            retryBudget = 0;
        }
    }

    /** Forget edge state and pending retries (player/world/API unavailable). */
    public void reset() {
        wasActive = false;
        retryBudget = 0;
    }
}
