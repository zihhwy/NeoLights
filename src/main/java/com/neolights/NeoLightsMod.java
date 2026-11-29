package com.neolights;

import com.mojang.logging.LogUtils;
import com.neolights.registry.ModRegistries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(NeoLightsMod.MOD_ID)
public class NeoLightsMod {
    public static final String MOD_ID = "neolights";
    public static final Logger LOGGER = LogUtils.getLogger();

    public NeoLightsMod(IEventBus modEventBus) {
        ModRegistries.register(modEventBus);
    }
}
