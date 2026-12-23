package com.ifels.cfx.epicfight;

import net.minecraft.client.entity.player.ClientPlayerEntity;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;

/**
 * Shared client-side accessors for Epic Fight 16.6.5's entity patch capability.
 */
final class EpicFightAccess {

    private EpicFightAccess() {
    }

    /**
     * @return the local player's {@link LocalPlayerPatch}, or null when the
     *         player is absent or the capability is not attached yet.
     */
    static LocalPlayerPatch localPlayerPatch(ClientPlayerEntity player) {
        if (player == null) {
            return null;
        }
        try {
            Object patch = player.getCapability(EpicFightCapabilities.CAPABILITY_ENTITY).orElse(null);
            return patch instanceof LocalPlayerPatch ? (LocalPlayerPatch) patch : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
