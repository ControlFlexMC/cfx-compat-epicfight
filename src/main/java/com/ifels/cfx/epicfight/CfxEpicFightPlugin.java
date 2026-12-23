package com.ifels.cfx.epicfight;

import com.ifels.controlflex.api.ActionLayer;
import com.ifels.controlflex.api.ActionRegistration;
import com.ifels.controlflex.api.ControlFlexApi;
import com.ifels.controlflex.api.IActionRegistrar;
import com.ifels.controlflex.api.ICameraLookConsumer;
import com.ifels.controlflex.api.ICompatAssetInstaller;
import com.ifels.controlflex.api.IControlFlexAction;
import com.ifels.controlflex.api.IControlFlexPlugin;
import com.ifels.controlflex.api.IPlayerStateRegistry;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/**
 * SPI plugin: deploys the Epic Fight compat config, exposes the camera look
 * consumer and drives the Epic Fight battle-mode player state.
 */
public class CfxEpicFightPlugin implements IControlFlexPlugin {

    private static final Logger LOGGER = LogManager.getLogger("cfx-compat-epicfight");
    private static final String COMPAT_RESOURCE = "/assets/cfx_compat_epicfight/compat/epicfight.json";
    // ControlFlex 0.9.1 publishes API 0.9.2.5; newer builds publish 0.9.3.
    // All API members used here exist since 0.9.2.5.
    private static final String MIN_API_VERSION = "0.9.2.5";

    private static CfxEpicFightPlugin instance;

    private final EpicFightStateBridge stateBridge = new EpicFightStateBridge();
    private final EpicFightWeaponSkillBridge weaponSkillBridge = new EpicFightWeaponSkillBridge();
    private final EpicFightGuardBridge guardBridge = new EpicFightGuardBridge();
    private final EpicFightAttackBridge attackBridge = new EpicFightAttackBridge();
    private IControlFlexAction guardAction;
    private IControlFlexAction attackAction;

    public static CfxEpicFightPlugin getInstance() {
        return instance;
    }

    /**
     * Camera turn takeover: when the Epic Fight 16.6.5 camera takes the turn
     * input (turning-locked action state), the consumer mirrors Epic Fight's
     * own {@code MixinMouseHelper} redirect.
     */
    @Override
    public ICameraLookConsumer cameraLookConsumer() {
        return new ICameraLookConsumer() {
            @Override
            public boolean consumeLook(float yaw, float pitch) {
                return EpicFightCameraBridge.tryConsumeCameraTurn(yaw, pitch);
            }
        };
    }

    @Override
    public String getModId() {
        return CfxEpicFightMod.MOD_ID;
    }

    @Override
    public void onInstallCompatConfigs(ICompatAssetInstaller installer) {
        Path modsDir = resolveModsDir();
        byte[] bundled = readClasspathResource(COMPAT_RESOURCE);

        if (bundled == null) {
            LOGGER.warn("[cfx-compat-epicfight] Bundled compat resource missing: {}", COMPAT_RESOURCE);
        } else if (modsDir == null) {
            LOGGER.warn("[cfx-compat-epicfight] Game directory unavailable; installing compat without SHA-1 gate");
            if (!installer.install(COMPAT_RESOURCE, CompatConfigInstaller.COMPAT_FILE_NAME)) {
                LOGGER.warn("[cfx-compat-epicfight] Failed to install {}", CompatConfigInstaller.COMPAT_FILE_NAME);
            }
        } else if (CompatConfigInstaller.needsOverwrite(bundled, modsDir.resolve(CompatConfigInstaller.COMPAT_FILE_NAME))) {
            if (installer.install(COMPAT_RESOURCE, CompatConfigInstaller.COMPAT_FILE_NAME)) {
                LOGGER.info("[cfx-compat-epicfight] Installed {} (SHA-1 differed or file missing)",
                        CompatConfigInstaller.COMPAT_FILE_NAME);
            } else {
                LOGGER.warn("[cfx-compat-epicfight] Failed to install {}", CompatConfigInstaller.COMPAT_FILE_NAME);
            }
        }

        if (modsDir != null) {
            Path legacy = modsDir.resolve(CompatConfigInstaller.LEGACY_FILE_NAME);
            boolean existed = java.nio.file.Files.isRegularFile(legacy);
            if (!CompatConfigInstaller.deleteLegacyFile(modsDir)) {
                LOGGER.warn("[cfx-compat-epicfight] Failed to delete leftover {}",
                        CompatConfigInstaller.LEGACY_FILE_NAME);
            } else if (existed) {
                LOGGER.info("[cfx-compat-epicfight] Deleted leftover {}",
                        CompatConfigInstaller.LEGACY_FILE_NAME);
            }
        }
    }

    /**
     * Registers the native ControlFlex guard and battle-attack actions
     * (in-game only, no default binding, no group scope so they stay visible in
     * the global action lists). ControlFlex attributes them to the Epic Fight
     * card through the bundled compat config's {@code cfxActions}.
     */
    @Override
    public void onRegisterActions(IActionRegistrar registrar) {
        if (!requireApiVersion(MIN_API_VERSION)) {
            LOGGER.warn("[cfx-compat-epicfight] ControlFlex API {}+ required for native actions, found: {} — not registered",
                    MIN_API_VERSION, ControlFlexApi.getApiVersion());
            return;
        }
        guardAction = registrar.register(
                ActionRegistration.builder(EpicFightGuardBridge.ACTION_ID)
                        .nameKey(EpicFightGuardBridge.NAME_KEY)
                        .layer(ActionLayer.IN_GAME)
                        .build());
        attackAction = registrar.register(
                ActionRegistration.builder(EpicFightAttackBridge.ACTION_ID)
                        .nameKey(EpicFightAttackBridge.NAME_KEY)
                        .layer(ActionLayer.IN_GAME)
                        .build());
        LOGGER.info("[cfx-compat-epicfight] Registered ControlFlex actions {} and {}",
                EpicFightGuardBridge.ACTION_ID, EpicFightAttackBridge.ACTION_ID);
    }

    @Override
    public void onControlFlexReady() {
        if (!requireApiVersion(MIN_API_VERSION)) {
            LOGGER.warn("[cfx-compat-epicfight] ControlFlex API {}+ required, found: {} — bridges disabled",
                    MIN_API_VERSION, ControlFlexApi.getApiVersion());
            return;
        }
        if (!ControlFlexApi.isAvailable()) {
            LOGGER.warn("[cfx-compat-epicfight] ControlFlex API not available — bridges disabled");
            return;
        }

        // Ticks (and ControlFlex lookups) stay off until the API is verified.
        instance = this;
        stateBridge.initialize();

        IPlayerStateRegistry registry = ControlFlexApi.getPlayerStateRegistry();
        if (registry != null) {
            boolean inBattleMode = registry.getState(EpicFightStateBridge.STATE_KEY);
            LOGGER.info("[cfx-compat-epicfight] EpicFight state bridge ready: battle_mode={}", inBattleMode);
        }
    }

    public EpicFightStateBridge getStateBridge() {
        return stateBridge;
    }

    public EpicFightWeaponSkillBridge getWeaponSkillBridge() {
        return weaponSkillBridge;
    }

    public EpicFightGuardBridge getGuardBridge() {
        return guardBridge;
    }

    public EpicFightAttackBridge getAttackBridge() {
        return attackBridge;
    }

    /** Handle of the registered {@code cfx_compat_epicfight:guard} action, or null if unregistered. */
    public IControlFlexAction getGuardAction() {
        return guardAction;
    }

    /** Handle of the registered {@code cfx_compat_epicfight:attack} action, or null if unregistered. */
    public IControlFlexAction getAttackAction() {
        return attackAction;
    }

    private static Path resolveModsDir() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.gameDir != null) {
            return mc.gameDir.toPath().resolve(CompatConfigInstaller.MODS_RELATIVE);
        }
        try {
            Path gameDir = FMLPaths.GAMEDIR.get();
            if (gameDir != null) {
                return gameDir.resolve(CompatConfigInstaller.MODS_RELATIVE);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[cfx-compat-epicfight] FMLPaths.GAMEDIR unavailable: {}", e.getMessage());
        }
        return null;
    }

    /** Java 8-compatible classpath resource read. */
    private static byte[] readClasspathResource(String resourcePath) {
        try (InputStream in = CfxEpicFightPlugin.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException e) {
            LOGGER.warn("[cfx-compat-epicfight] Failed to read {}: {}", resourcePath, e.getMessage());
            return null;
        }
    }
}
