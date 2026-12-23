package com.ifels.cfx.epicfight;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.events.engine.RenderEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;

/**
 * Forwards ControlFlex's camera turn to Epic Fight 16.6.5 in the same cases
 * where Epic Fight's {@code MixinMouseHelper} diverts the vanilla mouse turn:
 *
 * <ul>
 *   <li>turning-locked action state (and not riding a jumpable mount):
 *       rotate the Epic Fight render camera via
 *       {@link RenderEngine#setCameraRotation(float, float)};</li>
 *   <li>otherwise: mirror EF's non-locked branch by unlocking EF's render camera
 *       (if it was locked) and let ControlFlex write the player's rotation.</li>
 * </ul>
 */
public final class EpicFightCameraBridge {

    private EpicFightCameraBridge() {
    }

    /**
     * @return true = this frame's turn was consumed by Epic Fight (ControlFlex
     *         must not write the player's yaw/pitch); false = leave it to
     *         ControlFlex.
     */
    public static boolean tryConsumeCameraTurn(float yaw, float pitch) {
        try {
            Minecraft mc = Minecraft.getInstance();
            ClientPlayerEntity player = mc != null ? mc.player : null;
            if (player == null) {
                return false;
            }
            LocalPlayerPatch patch = EpicFightAccess.localPlayerPatch(player);
            if (patch == null) {
                return false;
            }

            CameraTurnDecision.Action action = CameraTurnDecision.decide(
                    patch.getEntityState().turningLocked(),
                    player.isRidingHorse());
            ClientEngine engine = ClientEngine.instance;
            RenderEngine renderEngine = engine != null ? engine.renderEngine : null;

            if (action == CameraTurnDecision.Action.ROTATE_CAMERA) {
                if (renderEngine == null) {
                    return false;
                }
                float effectivePitch = CameraTurnDecision.effectivePitch(
                        pitch, mc.gameSettings.invertMouse);
                // EF's MixinMouseHelper passes (pitch delta, yaw delta).
                renderEngine.setCameraRotation(effectivePitch, yaw);
                return true;
            }

            if (renderEngine != null && renderEngine.isPlayerRotationLocked()) {
                renderEngine.unlockRotation(player);
            }
            return false;
        } catch (Throwable t) {
            // EF in an abnormal state (patch not ready, etc.): fall back to ControlFlex.
            return false;
        }
    }
}
