package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionStateProvider;
import net.minecraft.client.KeyMapping;
import yesman.epicfight.client.input.EpicFightKeyMappings;

/**
 * Shared helpers for the Weapon Innate Skill bridge/Mixin.
 *
 * <p>The compat config routes {@code key.epicfight.weapon_innate_skill} through
 * the {@code keyMapping} channel only: no Forge mouse-button event is
 * broadcast, so Epic Fight's shared-left-button {@code attackKeyPressed} path
 * and other mods no longer react to the button. {@link EpicFightWeaponSkillBridge}
 * issues the execution request for the press; this helper keeps the held state
 * visible to Epic Fight's charge-release check even if another action clears the
 * shared mouse-button down state.</p>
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

    /** Treat the ControlFlex-held action as "key down" for the whole hold window. */
    public static boolean isHeldByControlFlex(KeyMapping key) {
        return key == EpicFightKeyMappings.WEAPON_INNATE_SKILL
                && isSharedDefaultKey()
                && isControlFlexActionActive();
    }
}
