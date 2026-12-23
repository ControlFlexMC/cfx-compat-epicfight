package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionStateProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.events.engine.ControllEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.network.EpicFightNetworkManager;
import yesman.epicfight.skill.SkillCategories;
import yesman.epicfight.skill.SkillContainer;

import java.util.HashSet;
import java.util.Set;

/**
 * Drives Epic Fight's Weapon Special Skill from the ControlFlex action
 * {@code epicfight:key.epicfight.weapon_special_skill}.
 *
 * <p>Epic Fight 16.6.5 binds {@code key.epicfight.weapon_special_skill} to the
 * same mouse button 0 as Attack by default and its
 * {@code SpecialAttackKeyMapping} refuses that shared input in the Forge event
 * path (the shared-key route is EF's separate hold-attack tick logic). The
 * compat config routes the action through the {@code keyMapping} channel only,
 * so no shared left-click event is broadcast. Instead this bridge polls the
 * ControlFlex action once per client tick, issues Epic Fight's dedicated-key
 * execution request ({@code sendExecuteRequest}) on the press edge, retries
 * within Epic Fight's {@code reserveCounter} budget and sends the queued
 * packets to the server.</p>
 *
 * <p>Hold-to-trigger for Attack itself is covered by
 * {@link EpicFightInputSupport} + the {@code ControllEngine.isKeyDown} mixin,
 * which keeps Epic Fight's native long-press path working with a gamepad-held
 * attack button.</p>
 */
public class EpicFightWeaponSkillBridge {

    private static final Logger LOGGER = LogManager.getLogger("cfx-compat-epicfight");

    private final WeaponSkillPressController controller = new WeaponSkillPressController();
    private final Set<Object> pendingPackets = new HashSet<Object>();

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
            ClientPlayerEntity player = mc != null ? mc.player : null;
            if (player == null) {
                controller.reset();
                return;
            }
            LocalPlayerPatch patch = EpicFightAccess.localPlayerPatch(player);
            ClientEngine clientEngine = ClientEngine.instance;
            ControllEngine engine = clientEngine != null ? clientEngine.inputController : null;
            if (patch == null || engine == null) {
                controller.reset();
                return;
            }

            boolean active = provider.isGameActionActive(EpicFightInputSupport.WEAPON_SPECIAL_ACTION_ID);
            if (!controller.beginTick(active, patch.isBattleMode())) {
                return;
            }

            if (player.isSpectator()) {
                controller.onAttemptResult(true);
                return;
            }
            SkillContainer skill = patch.getSkill(SkillCategories.WEAPON_SPECIAL_ATTACK);
            if (skill == null || skill.getSkill() == null) {
                controller.onAttemptResult(true);
                return;
            }

            pendingPackets.clear();
            boolean executed = skill.sendExecuteRequest(patch, pendingPackets);
            controller.onAttemptResult(executed);
            if (executed) {
                for (Object packet : pendingPackets) {
                    EpicFightNetworkManager.sendToServer(packet);
                }
                engine.lockHotkeys();
            }
        } catch (Throwable t) {
            controller.reset();
            LOGGER.warn("[EpicFightWeaponSkillBridge] tick failed: {}", t.toString());
        }
    }
}
