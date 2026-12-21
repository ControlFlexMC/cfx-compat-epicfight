package com.ifels.cfx.epicfight.mixin;

import com.ifels.cfx.epicfight.EpicFightWeaponSkillSupport;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import yesman.epicfight.client.events.engine.ControllEngine;
import yesman.epicfight.client.input.EpicFightKeyMappings;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.skill.SkillSlot;
import yesman.epicfight.skill.SkillSlots;

/**
 * Fixes ControlFlex gamepad dispatch of the Weapon Innate Skill
 * ({@code epicfight:key.epicfight.weapon_innate_skill}) on Epic Fight 19.5.26.
 *
 * <p>Epic Fight's default WEAPON_INNATE_SKILL and ATTACK mappings share mouse
 * button 0. Its {@code attackKeyPressed} clears the down state of all mappings
 * on that key and hold detection then polls the raw GLFW mouse button, which
 * ControlFlex cannot satisfy. When ControlFlex holds the action, these
 * injections make {@code isKeyDown(WEAPON_INNATE_SKILL)} report true and route
 * the press through Epic Fight's own distinct-key branch (immediate
 * {@code sendExecuteRequest} + reserve retry). Physical mouse/keyboard input is
 * untouched because every hook is gated on the ControlFlex action being active.</p>
 */
@Mixin(value = ControllEngine.class, remap = false)
public abstract class ControllEngineMixin {

    @Shadow
    private LocalPlayer player;

    @Shadow
    private LocalPlayerPatch playerpatch;

    @Shadow
    private KeyMapping currentChargingKey;

    @Shadow
    private boolean weaponInnatePressToggle;

    @Shadow
    private int weaponInnatePressCounter;

    @Shadow
    protected abstract void reserveKey(SkillSlot slot, KeyMapping keyMapping);

    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true, remap = false)
    private void cfx$weaponInnateHeldByControlFlex(KeyMapping key, CallbackInfoReturnable<Boolean> cir) {
        if (EpicFightWeaponSkillSupport.isHeldByControlFlex(key)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "weaponInnateSkillKeyPressed", at = @At("HEAD"), cancellable = true, remap = false)
    private void cfx$weaponInnateDedicatedTrigger(KeyMapping key, int action, CallbackInfo ci) {
        if (key != EpicFightKeyMappings.WEAPON_INNATE_SKILL) {
            return;
        }
        if (!EpicFightWeaponSkillSupport.shouldInterceptPress(action)) {
            return;
        }
        ci.cancel();
        this.weaponInnatePressToggle = false;
        this.weaponInnatePressCounter = 0;
        if (this.playerpatch == null || this.player == null) {
            return;
        }
        if (!this.playerpatch.isBattleMode() || this.currentChargingKey == key) {
            return;
        }
        ControllEngine engine = (ControllEngine) (Object) this;
        if (this.playerpatch.getSkill(SkillSlots.WEAPON_INNATE)
                .sendExecuteRequest(this.playerpatch, engine).shouldReserverKey()) {
            if (!this.player.isSpectator()) {
                this.reserveKey(SkillSlots.WEAPON_INNATE, key);
            }
        }
    }
}
