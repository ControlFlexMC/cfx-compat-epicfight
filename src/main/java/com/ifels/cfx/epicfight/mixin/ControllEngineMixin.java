package com.ifels.cfx.epicfight.mixin;

import com.ifels.cfx.epicfight.EpicFightInputSupport;
import net.minecraft.client.settings.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import yesman.epicfight.client.events.engine.ControllEngine;

/**
 * Makes Epic Fight 16.6.5's raw-GLFW key poll see ControlFlex-held gamepad
 * actions.
 *
 * <p>Epic Fight's {@code ControllEngine.isKeyDown(KeyBinding)} only queries
 * {@code GLFW.glfwGetKey} / {@code glfwGetMouseButton}, so synthetic gamepad
 * presses are invisible. While ControlFlex reports the corresponding action
 * active, this hook reports the key as down; physical mouse/keyboard input
 * (ControlFlex action inactive) falls through to Epic Fight's original
 * code.</p>
 */
@Mixin(value = ControllEngine.class, remap = false)
public abstract class ControllEngineMixin {

    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true, remap = false)
    private void cfx$keyDownFromControlFlex(KeyBinding key, CallbackInfoReturnable<Boolean> cir) {
        if (EpicFightInputSupport.isHeldByControlFlex(key)) {
            cir.setReturnValue(true);
        }
    }
}
