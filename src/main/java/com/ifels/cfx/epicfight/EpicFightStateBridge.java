package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IPlayerStateRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;

/**
 * Pushes Epic Fight's battle/vanilla mode to ControlFlex as player state
 * {@code epicfight:battle_mode}.
 *
 * <p>Epic Fight 1.19.2 has no mode-change Forge event (mode is flipped directly
 * through {@code PlayerPatch.toBattleMode/toMiningMode} and synced by packets),
 * so the mode is polled once per client tick and pushed only on change.</p>
 */
public class EpicFightStateBridge {

    private static final Logger LOGGER = LogManager.getLogger("cfx-compat-epicfight");

    public static final String STATE_KEY = "epicfight:battle_mode";

    private final BattleModeTracker tracker = new BattleModeTracker();
    private boolean initialized = false;
    private boolean pushed = false;

    public void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        tick();
        LOGGER.info("[EpicFightStateBridge] Initialized, initial epicFightMode={}", tracker.current());
    }

    public void tick() {
        if (!initialized) {
            return;
        }
        boolean mode = queryCurrentMode();
        boolean changed = tracker.update(mode);
        if (changed || !pushed) {
            pushed = pushState(mode);
            if (pushed && changed) {
                LOGGER.info("[EpicFightStateBridge] battle_mode pushed: {}", mode);
            }
        }
    }

    private static boolean queryCurrentMode() {
        try {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null) {
                return false;
            }
            LocalPlayerPatch patch = EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class);
            return patch != null && patch.isBattleMode();
        } catch (Exception e) {
            LOGGER.warn("[EpicFightStateBridge] Failed to query EpicFight mode: {}", e.getMessage());
            return false;
        }
    }

    private static boolean pushState(boolean mode) {
        try {
            IPlayerStateRegistry registry = ControlFlexApi.getPlayerStateRegistry();
            if (registry == null) {
                LOGGER.warn("[EpicFightStateBridge] PlayerStateRegistry unavailable; will retry");
                return false;
            }
            registry.setState(STATE_KEY, mode);
            return true;
        } catch (Exception e) {
            LOGGER.warn("[EpicFightStateBridge] Failed to push battle_mode: {}", e.getMessage());
            return false;
        }
    }
}
