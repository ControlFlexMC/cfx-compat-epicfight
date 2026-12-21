package com.ifels.cfx.epicfight;

/**
 * Deduplicates {@code epicfight:battle_mode} state pushes. The first observed
 * value always needs a push so ControlFlex receives an explicit initial state.
 */
public final class BattleModeTracker {

    private boolean known = false;
    private boolean mode = false;

    /** @return true when the state must be pushed (first observation or changed value). */
    public boolean update(boolean current) {
        if (known && mode == current) {
            return false;
        }
        known = true;
        mode = current;
        return true;
    }

    public boolean current() {
        return mode;
    }
}
