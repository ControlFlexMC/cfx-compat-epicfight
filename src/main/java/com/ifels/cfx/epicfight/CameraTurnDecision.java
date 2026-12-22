package com.ifels.cfx.epicfight;

/**
 * Pure decision logic mirroring Epic Fight 1.18.2's {@code MixinMouseHandler}
 * redirect on {@code LocalPlayer.turn(yRot, xRot)}.
 *
 * <p>In EF 18.5.26 the redirect reads:
 * <pre>
 * if (!turningLocked || ridingJumpable) {
 *     if (!targetLockedOn) player.turn(d2, d3);   // else: drop the turn
 * } else {
 *     rotateCameraByMouseInput(d3, d2);           // (pitch, yaw)
 * }
 * </pre>
 * Branch order matters: {@code turningLocked && targetLockedOn} still rotates
 * the camera in EF.</p>
 */
public final class CameraTurnDecision {

    public enum Action {
        /** Not consumed: ControlFlex keeps its normal player-turn write. */
        PASS_THROUGH,
        /** Consumed and discarded (target locked on). */
        DROP,
        /** Consumed and forwarded to EF's render camera. */
        ROTATE_CAMERA
    }

    private CameraTurnDecision() {
    }

    public static Action decide(boolean turningLocked, boolean ridingJumpable, boolean targetLockedOn) {
        if (turningLocked && !ridingJumpable) {
            return Action.ROTATE_CAMERA;
        }
        return targetLockedOn ? Action.DROP : Action.PASS_THROUGH;
    }

    /**
     * EF's mouse redirect receives the pitch delta after vanilla's
     * {@code invertYMouse} has been applied. ControlFlex's consumer callback runs
     * before that inversion, so apply it here when forwarding to EF.
     */
    public static float effectivePitch(float pitch, boolean invertY) {
        return invertY ? -pitch : pitch;
    }
}
