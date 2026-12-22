package com.ifels.cfx.epicfight;

/**
 * Ownership state machine for injecting the held use key while the ControlFlex
 * guard action ({@code cfx_compat_epicfight:guard}) is active.
 *
 * <p>Epic Fight 18.5.26 has no guard key binding ({@code key.epicfight.guard}
 * is never registered, and {@code guardPressed} is an empty stub). Guarding is
 * driven by the vanilla use key instead: holding {@code options.keyUse} makes
 * {@code Minecraft.handleKeybinds()} call {@code startUseItem()}, Forge fires
 * {@code PlayerInteractEvent.RightClickItem}, and {@code GuardSkill} turns that
 * into {@code startUsingItem(MAIN_HAND)}. Releasing the key lets vanilla call
 * {@code releaseUsingItem}.</p>
 *
 * <p>So this bridge only has to hold {@code keyUse} down while the guard action
 * is active and release it afterwards. Ownership matters for two reasons:</p>
 * <ul>
 *   <li>if the key is already down from another source (ControlFlex's Use
 *       action or the physical mouse button), the guard borrows it and must not
 *       clear it on release;</li>
 *   <li>if a screen opens or the player disappears, any key we injected must be
 *       released immediately so it cannot click through the GUI.</li>
 * </ul>
 */
public final class GuardUseInjection {

    public enum Step {
        /** No change to the use key this tick. */
        NONE,
        /** Set the use key down. */
        PRESS,
        /** Set the use key up. */
        RELEASE
    }

    private boolean owned;

    /**
     * Call once per client tick.
     *
     * @param guardActive   the ControlFlex guard action reports active
     * @param canInject     a game screen is open / player is present (safe to hold use)
     * @param useDown       {@code options.keyUse.isDown()} right now
     * @param otherUseHolds ControlFlex's built-in Use action is active (an external holder)
     * @return what the caller should do with the use key this tick
     */
    public Step tick(boolean guardActive, boolean canInject, boolean useDown, boolean otherUseHolds) {
        if (guardActive && canInject) {
            if (!useDown) {
                // Up (or cleared mid-hold by another path): press it and own it.
                owned = true;
                return Step.PRESS;
            }
            // Down already: either our own injection or an external holder borrows the key.
            return Step.NONE;
        }

        if (owned) {
            owned = false;
            if (!otherUseHolds) {
                return Step.RELEASE;
            }
            // An external holder still needs the key down; hand ownership over to it.
        }
        return Step.NONE;
    }

    /** True when the current key-down state was injected by this bridge. */
    public boolean isOwned() {
        return owned;
    }

    /** Forget ownership without emitting a step (player/world gone, API unavailable). */
    public void reset() {
        owned = false;
    }
}
