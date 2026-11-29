package com.neolights.network;

import com.neolights.data.ControllerStateSnapshot;
import net.minecraft.core.BlockPos;

/**
 * Dist-safe client callback interface for opening/refreshing the Wall Controller GUI.
 */
public interface ClientPacketHandler {
    void onOpenControllerGui(BlockPos controllerPos, ControllerStateSnapshot state);
}
