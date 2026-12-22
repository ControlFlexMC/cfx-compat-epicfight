package com.ifels.cfx.epicfight;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.events.engine.RenderEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;

/**
 * Forwards ControlFlex's direct / smooth-direct camera turn to Epic Fight
 * 1.18.2 in the same cases where Epic Fight's {@code MixinMouseHandler}
 * diverts the vanilla mouse turn:
 *
 * <ul>
 *   <li>turning-locked action state (and not riding a jumpable mount):
 *       rotate the Epic Fight render camera via
 *       {@link RenderEngine#rotateCameraByMouseInput(float, float)};</li>
 *   <li>target locked on: drop the turn (the camera stays locked to the target).</li>
 * </ul>
 *
 * Anything else falls back to ControlFlex's normal player rotation.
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
            LocalPlayer player = mc.player;
            if (player == null) {
                return false;
            }
            LocalPlayerPatch patch = EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class);
            if (patch == null) {
                return false;
            }

            CameraTurnDecision.Action action = CameraTurnDecision.decide(
                    patch.getEntityState().turningLocked(),
                    player.isRidingJumpable(),
                    patch.isTargetLockedOn()
            );
            switch (action) {
                case DROP:
                    return true;
                case ROTATE_CAMERA: {
                    ClientEngine engine = ClientEngine.getInstance();
                    RenderEngine renderEngine = engine != null ? engine.renderEngine : null;
                    if (renderEngine == null) {
                        return false;
                    }
                    // MC 1.18.2 exposes invertYMouse as a plain boolean option field.
                    float effectivePitch = CameraTurnDecision.effectivePitch(
                            pitch, mc.options.invertYMouse);
                    // EF's MixinMouseHandler passes (xRot delta, yRot delta).
                    renderEngine.rotateCameraByMouseInput(effectivePitch, yaw);
                    return true;
                }
                default:
                    return false;
            }
        } catch (Throwable t) {
            // EF in an abnormal state (patch not ready, etc.): fall back to ControlFlex.
            return false;
        }
    }
}
