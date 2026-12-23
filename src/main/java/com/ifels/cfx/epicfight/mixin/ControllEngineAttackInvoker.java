package com.ifels.cfx.epicfight.mixin;

import net.minecraft.client.settings.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import yesman.epicfight.client.events.engine.ControllEngine;

/**
 * Exposes Epic Fight 16.6.5's private {@code attackKeyPressed(KeyBinding, int)}
 * so the native {@code cfx_compat_epicfight:attack} bridge can feed the same
 * press state machine as a real attack key press, without broadcasting a Forge
 * mouse-button event to other mods.
 */
@Mixin(value = ControllEngine.class, remap = false)
public interface ControllEngineAttackInvoker {

    @Invoker(value = "attackKeyPressed", remap = false)
    void cfx$attackKeyPressed(KeyBinding key, int action);
}
