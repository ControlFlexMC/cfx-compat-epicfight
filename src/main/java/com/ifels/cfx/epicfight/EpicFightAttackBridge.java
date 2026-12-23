package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.IControlFlexAction;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.events.engine.ControllEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import com.ifels.cfx.epicfight.mixin.ControllEngineAttackInvoker;

/**
 * Drives Epic Fight's basic attack from the native ControlFlex action
 * {@code cfx_compat_epicfight:attack}, in battle mode only.
 *
 * <p>Epic Fight 16.6.5 does not read vanilla {@code keyBindAttack.isDown()} for
 * battle attacks: its {@code attackKeyPressed} handler (triggered by a Forge
 * mouse/key input event) arms {@code mouseLeftPressToggle}, and
 * {@code ControllEngine.tick()} then chooses basic/air attack on release or
 * Weapon Special Skill on a long hold. On the action's rising edge in battle
 * mode this bridge invokes that private handler through the Mixin invoker, so
 * tap/hold/release semantics and the long-press shared-key path match a real
 * attack-key press, without broadcasting a Forge left-click event.</p>
 *
 * <p>Hold detection is covered by {@link EpicFightInputSupport}: while either
 * ControlFlex's built-in {@code attack} or this action is active,
 * {@code ControllEngine.isKeyDown(keyBindAttack)} reports true.</p>
 */
public class EpicFightAttackBridge {

    private static final Logger LOGGER = LogManager.getLogger("cfx-compat-epicfight");

    /** Registered native ControlFlex action (attributed via compat {@code cfxActions}). */
    public static final String ACTION_ID = EpicFightInputSupport.ATTACK_ACTION_ID;
    public static final String NAME_KEY = "key.cfx_compat_epicfight.attack";

    private final AttackPressController controller = new AttackPressController();

    public void tick() {
        try {
            CfxEpicFightPlugin plugin = CfxEpicFightPlugin.getInstance();
            IControlFlexAction action = plugin != null ? plugin.getAttackAction() : null;
            Minecraft mc = Minecraft.getInstance();
            ClientPlayerEntity player = mc != null ? mc.player : null;
            GameSettings settings = mc != null ? mc.gameSettings : null;
            if (action == null || player == null || settings == null) {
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

            boolean active = action.isActive();
            if (!controller.beginTick(active, patch.isBattleMode())) {
                return;
            }
            if (player.isSpectator()) {
                return;
            }
            ((ControllEngineAttackInvoker) (Object) engine)
                    .cfx$attackKeyPressed(settings.keyBindAttack, 1);
        } catch (Throwable t) {
            controller.reset();
            LOGGER.warn("[EpicFightAttackBridge] tick failed: {}", t.toString());
        }
    }
}
