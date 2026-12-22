package com.ifels.cfx.epicfight.mixin;

import com.ifels.cfx.epicfight.EpicFightWeaponSkillSupport;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import yesman.epicfight.client.events.engine.ControllEngine;

/**
 * Keeps Epic Fight's hold / charge-release check for the Weapon Innate Skill
 * working while a ControlFlex action drives it.
 *
 * <p>Epic Fight 18.5.26 binds {@code WEAPON_INNATE_SKILL} and {@code ATTACK} to
 * the same mouse button 0 by default. Its own {@code attackKeyPressed} clears
 * the down state of every {@code KeyMapping} on that key, so
 * {@code isKeyDown(WEAPON_INNATE_SKILL)} can turn false mid-hold when another
 * ControlFlex action sharing the key fires. While ControlFlex reports the
 * weapon innate action active, the hook reports the key as down; physical
 * mouse/keyboard input (ControlFlex action inactive) is untouched.</p>
 */
@Mixin(value = ControllEngine.class, remap = false)
public abstract class ControllEngineMixin {

    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true, remap = false)
    private void cfx$weaponInnateHeldByControlFlex(KeyMapping key, CallbackInfoReturnable<Boolean> cir) {
        if (EpicFightWeaponSkillSupport.isHeldByControlFlex(key)) {
            cir.setReturnValue(true);
        }
    }
}
