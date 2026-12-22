package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionStateProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.events.engine.ControllEngine;
import yesman.epicfight.client.input.EpicFightKeyMappings;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.skill.ChargeableSkill;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.skill.SkillSlots;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.entity.eventlistener.SkillExecuteEvent;

/**
 * Drives Epic Fight's Weapon Innate Skill from the ControlFlex action
 * {@code epicfight:key.epicfight.weapon_innate_skill}.
 *
 * <p>The compat config routes that action through the {@code keyMapping}
 * channel only, so no Forge mouse-button event is broadcast for it. Triggering
 * Epic Fight's own {@code weaponInnateSkillKeyPressed} through the shared
 * left-mouse binding also fired {@code attackKeyPressed} for the same event,
 * which wiped the pressed state and raced with the request (tap-to-attack,
 * mining branch, desynced charge). Instead the bridge polls the ControlFlex
 * action state once per client tick, issues Epic Fight's dedicated-key request
 * ({@code sendExecuteRequest}) on the press edge, and retries for Epic Fight's
 * reserve budget while the request is not yet executable.</p>
 */
public class EpicFightWeaponSkillBridge {

    private static final Logger LOGGER = LogManager.getLogger("cfx-compat-epicfight");

    private final WeaponSkillPressController controller = new WeaponSkillPressController();

    public void tick() {
        try {
            IActionStateProvider provider = ControlFlexApi.isAvailable()
                    ? ControlFlexApi.getActionStateProvider()
                    : null;
            if (provider == null) {
                controller.reset();
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc != null ? mc.player : null;
            if (player == null) {
                controller.reset();
                return;
            }
            LocalPlayerPatch patch = EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class);
            ClientEngine clientEngine = ClientEngine.getInstance();
            ControllEngine engine = clientEngine != null ? clientEngine.controllEngine : null;
            if (patch == null || engine == null) {
                controller.reset();
                return;
            }

            boolean active = provider.isGameActionActive(EpicFightWeaponSkillSupport.WEAPON_INNATE_ACTION_ID);
            if (!controller.beginTick(active, patch.isBattleMode())) {
                return;
            }

            if (player.isSpectator() || isAlreadyChargingWeaponInnate(patch)) {
                controller.onAttemptResult(false, true);
                return;
            }
            SkillContainer skill = patch.getSkill(SkillSlots.WEAPON_INNATE);
            if (skill == null || skill.getSkill() == null) {
                controller.onAttemptResult(false, true);
                return;
            }

            SkillExecuteEvent event = skill.sendExecuteRequest(patch, engine);
            controller.onAttemptResult(event.isExecutable(), event.isCanceled());
        } catch (Throwable t) {
            controller.reset();
            LOGGER.warn("[EpicFightWeaponSkillBridge] tick failed: {}", t.toString());
        }
    }

    private static boolean isAlreadyChargingWeaponInnate(LocalPlayerPatch patch) {
        ChargeableSkill charging = patch.getChargingSkill();
        return charging != null && charging.getKeyMapping() == EpicFightKeyMappings.WEAPON_INNATE_SKILL;
    }
}
