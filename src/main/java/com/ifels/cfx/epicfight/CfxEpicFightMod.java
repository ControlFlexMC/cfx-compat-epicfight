package com.ifels.cfx.epicfight;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(CfxEpicFightMod.MOD_ID)
public class CfxEpicFightMod {
    public static final String MOD_ID = "cfx_compat_epicfight";

    public CfxEpicFightMod() {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(this);
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        CfxEpicFightPlugin plugin = CfxEpicFightPlugin.getInstance();
        if (plugin != null) {
            plugin.getStateBridge().tick();
            plugin.getWeaponSkillBridge().tick();
            plugin.getGuardBridge().tick();
            plugin.getAttackBridge().tick();
        }
    }
}
