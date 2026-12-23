package com.ifels.cfx.epicfight;

/**
 * Pure decision logic mirroring Epic Fight 16.6.5's {@code MixinMouseHelper}
 * redirect on the mouse turn (the target of {@code player.turn}).
 *
 * <p>In EF 16.6.5 the redirect reads:
 * <pre>
 * if (turningLocked && !ridingJumpable) {
 *     setCameraRotation(pitch * invertSign, yaw);
 * } else {
 *     if (playerRotationLocked) unlockRotation(player);
 *     player.turn(yaw, pitch * invertSign);
 * }
 * </pre>
 *
 * Epic Fight 16.6.5 has no lock-on feature, so there is no {@code DROP} case:
 * the non-locked branch always lets the player turn proceed.</p>
 */
public final class CameraTurnDecision {

    public enum Action {
        /** Not consumed: ControlFlex keeps its normal player-turn write. */
        PASS_THROUGH,
        /** Consumed and forwarded to EF's render camera. */
        ROTATE_CAMERA
    }

    private CameraTurnDecision() {
    }

    public static Action decide(boolean turningLocked, boolean ridingJumpable) {
        if (turningLocked && !ridingJumpable) {
            return Action.ROTATE_CAMERA;
        }
        return Action.PASS_THROUGH;
    }

    /**
     * EF's mouse redirect applies {@code invertYMouse} to the pitch delta before
     * forwarding it. ControlFlex's consumer callback runs before that inversion,
     * so apply it here when forwarding to EF.
     */
    public static float effectivePitch(float pitch, boolean invertY) {
        return invertY ? -pitch : pitch;
    }
}
