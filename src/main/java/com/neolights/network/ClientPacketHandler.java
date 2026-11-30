package com.neolights.network;

import com.neolights.data.ControllerStateSnapshot;
import net.minecraft.core.BlockPos;

/**
 * Dist-safe client callback interface for opening/refreshing NeoLights GUIs.
 */
public interface ClientPacketHandler {
    void onOpenControllerGui(BlockPos controllerPos, ControllerStateSnapshot state);

    void onOpenFixtureGui(ModNetwork.OpenFixtureGuiPayload payload);

    void onOpenShortcutGui(ModNetwork.OpenShortcutGuiPayload payload);

    void onOpenSensorGui(ModNetwork.OpenSensorGuiPayload payload);
}
