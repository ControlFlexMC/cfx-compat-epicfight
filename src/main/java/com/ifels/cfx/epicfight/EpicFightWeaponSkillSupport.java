package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionStateProvider;
import net.minecraft.client.KeyMapping;
import yesman.epicfight.client.input.EpicFightKeyMappings;

/**
 * Runtime glue between ControlFlex action state and Epic Fight
 * {@code ControllEngine} (called from {@code ControllEngineMixin}).
 */
public final class EpicFightWeaponSkillSupport {

    public static final String WEAPON_INNATE_ACTION_ID = "epicfight:key.epicfight.weapon_innate_skill";

    private EpicFightWeaponSkillSupport() {
    }

    /** True while Epic Fight still uses its default shared mouse-button-0 binding. */
    public static boolean isSharedDefaultKey() {
        return EpicFightKeyMappings.WEAPON_INNATE_SKILL.getKey().equals(EpicFightKeyMappings.ATTACK.getKey());
    }

    public static boolean isControlFlexActionActive() {
        if (!ControlFlexApi.isAvailable()) {
            return false;
        }
        IActionStateProvider provider = ControlFlexApi.getActionStateProvider();
        return provider != null && provider.isGameActionActive(WEAPON_INNATE_ACTION_ID);
    }

    /** Should this press event be handled with Epic Fight's dedicated-key branch? */
    public static boolean shouldInterceptPress(int action) {
        return WeaponSkillDispatch.shouldIntercept(
                isSharedDefaultKey(), action == 1, isControlFlexActionActive());
    }

    /** Treat the ControlFlex-held action as "key down" for the whole hold window. */
    public static boolean isHeldByControlFlex(KeyMapping key) {
        return key == EpicFightKeyMappings.WEAPON_INNATE_SKILL
                && isSharedDefaultKey()
                && isControlFlexActionActive();
    }
}
