package com.ifels.cfx.epicfight;

/**
 * Pure dispatch rule for Epic Fight 1.19.2's Weapon Innate Skill key.
 *
 * <p>By default Epic Fight binds {@code WEAPON_INNATE_SKILL} and {@code ATTACK}
 * to the same key (mouse button 0). On a press of that shared key,
 * {@code ControllEngine.attackKeyPressed} wipes the down state of every
 * {@code KeyMapping} on the key and relies on the raw GLFW mouse button for
 * hold detection — something a ControlFlex gamepad press can never satisfy.
 * When ControlFlex drives the action, the bridge instead routes the press
 * through Epic Fight's own separate-key path (immediate execution request).
 * Physical mouse/keyboard players (ControlFlex action inactive) are untouched.</p>
 */
public final class WeaponSkillDispatch {

    private WeaponSkillDispatch() {
    }

    public static boolean shouldIntercept(boolean sharedKey, boolean actionPressed, boolean controlFlexActionActive) {
        return actionPressed && sharedKey && controlFlexActionActive;
    }
}
