package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionStateProvider;
import com.ifels.controlflex.api.IControlFlexAction;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import yesman.epicfight.client.input.EpicFightKeyMappings;

/**
 * Drives Epic Fight's guard from the ControlFlex action
 * {@code cfx_compat_epicfight:guard} by injecting the vanilla use key.
 *
 * <p>Epic Fight 16.6.5 never registers a {@code key.epicfight.guard} KeyBinding
 * and guarding is triggered by the vanilla {@code gameSettings.keyBindUseItem}
 * key (see {@link GuardUseInjection}). While the registered guard action is
 * active and no screen is open, this bridge holds the use key down so the
 * normal {@code startUseItem -> RightClickItem -> GuardSkill} chain runs, and
 * releases it afterwards (unless ControlFlex's own Use action is still held).</p>
 */
public class EpicFightGuardBridge {

    private static final Logger LOGGER = LogManager.getLogger("cfx-compat-epicfight");

    /** Registered native ControlFlex action (attributed via compat {@code cfxActions}). */
    public static final String ACTION_ID = "cfx_compat_epicfight:guard";
    public static final String NAME_KEY = "key.cfx_compat_epicfight.guard";

    /** ControlFlex's built-in use action id (see ControlFlex {@code ActionId.USE}). */
    private static final String CFX_USE_ACTION_ID = "use";

    private final GuardUseInjection state = new GuardUseInjection();

    public void tick() {
        try {
            Minecraft mc = Minecraft.getInstance();
            GameSettings settings = mc != null ? mc.gameSettings : null;
            if (settings == null) {
                state.reset();
                return;
            }

            CfxEpicFightPlugin plugin = CfxEpicFightPlugin.getInstance();
            IControlFlexAction action = plugin != null ? plugin.getGuardAction() : null;
            boolean guardActive = action != null && action.isActive();
            boolean canInject = mc.player != null && mc.world != null && mc.currentScreen == null;
            boolean useDown = settings.keyBindUseItem.isKeyDown();
            boolean otherUseHolds = isControlFlexUseActive();

            GuardUseInjection.Step step = state.tick(guardActive, canInject, useDown, otherUseHolds);
            if (step != GuardUseInjection.Step.NONE) {
                settings.keyBindUseItem.setPressed(step == GuardUseInjection.Step.PRESS);
            }
        } catch (Throwable t) {
            state.reset();
            LOGGER.warn("[EpicFightGuardBridge] tick failed: {}", t.toString());
        }
    }

    static boolean isControlFlexUseActive() {
        IActionStateProvider provider = ControlFlexApi.isAvailable()
                ? ControlFlexApi.getActionStateProvider()
                : null;
        return provider != null && provider.isGameActionActive(CFX_USE_ACTION_ID);
    }
}
