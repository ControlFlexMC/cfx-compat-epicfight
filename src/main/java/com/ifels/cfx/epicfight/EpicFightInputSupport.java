package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionStateProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import yesman.epicfight.client.input.EpicFightKeyMappings;

/**
 * Shared helpers for the Weapon Special Skill bridge and the
 * {@code ControllEngine.isKeyDown} mixin.
 *
 * <p>Epic Fight 16.6.5 answers "is this key held" through
 * {@code ControllEngine.isKeyDown(KeyBinding)}, which polls GLFW directly and
 * never looks at {@code KeyBinding.isKeyDown()}. ControlFlex input is synthetic,
 * so a gamepad-held action is invisible to it. While ControlFlex reports the
 * matching action active, the mixin reports the key as down; physical
 * mouse/keyboard input is untouched because the ControlFlex action is inactive
 * in that case.</p>
 */
public final class EpicFightInputSupport {

    /** Dynamic ControlFlex action id for {@code key.epicfight.weapon_special_skill}. */
    public static final String WEAPON_SPECIAL_ACTION_ID = "epicfight:key.epicfight.weapon_special_skill";
    /** Dynamic ControlFlex action id for {@code key.epicfight.show_tooltip}. */
    public static final String SHOW_TOOLTIP_ACTION_ID = "epicfight:key.epicfight.show_tooltip";
    /** Registered native ControlFlex battle-attack action. */
    public static final String ATTACK_ACTION_ID = "cfx_compat_epicfight:attack";

    private EpicFightInputSupport() {
    }

    private static IActionStateProvider provider() {
        if (!ControlFlexApi.isAvailable()) {
            return null;
        }
        return ControlFlexApi.getActionStateProvider();
    }

    public static boolean isControlFlexGameActionActive(String actionId) {
        IActionStateProvider provider = provider();
        return provider != null && provider.isGameActionActive(actionId);
    }

    public static boolean isControlFlexGuiActionActive(String actionId) {
        IActionStateProvider provider = provider();
        return provider != null && provider.isGuiActionActive(actionId);
    }

    /**
     * Whether {@code ControllEngine.isKeyDown(key)} should report the key held
     * because ControlFlex is keeping the matching action active.
     */
    public static boolean isHeldByControlFlex(KeyBinding key) {
        if (key == null) {
            return false;
        }
        IActionStateProvider provider = provider();
        if (provider == null) {
            return false;
        }
        if (key == EpicFightKeyMappings.SPECIAL_SKILL_TOOLTIP) {
            // Item tooltips are shown while a screen (inventory) is open, so the
            // compat entry lives in screenKeys and ControlFlex tracks it as a GUI
            // action. Also accept the in-game action id and a physical hold.
            return provider.isGuiActionActive(SHOW_TOOLTIP_ACTION_ID)
                    || provider.isGameActionActive(SHOW_TOOLTIP_ACTION_ID)
                    || key.isKeyDown();
        }
        Minecraft mc = Minecraft.getInstance();
        GameSettings settings = mc != null ? mc.gameSettings : null;
        if (settings == null) {
            return false;
        }
        if (key == settings.keyBindAttack) {
            // Attack hold: Epic Fight's long-press window checks the attack key
            // while charging the shared-key Weapon Special Skill. Both the
            // built-in attack action and the native battle-only attack action
            // count as held.
            return provider.isGameActionActive("attack")
                    || provider.isGameActionActive(ATTACK_ACTION_ID);
        }
        if (key == settings.keyBindSneak) {
            // Epic Fight polls sneak while deciding whether a dodge bound to the
            // sneak key should stay held instead of dodging.
            return provider.isGameActionActive("sneak");
        }
        if (key == settings.keyBindBack) {
            // LocalPlayerPatch.shouldBlockMoving() reads the "back" key.
            return provider.isGameActionActive("move_backward");
        }
        return false;
    }
}
