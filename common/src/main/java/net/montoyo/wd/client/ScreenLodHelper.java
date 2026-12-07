package net.montoyo.wd.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.config.ClientConfig;
import net.montoyo.wd.entity.ScreenBlockEntity;

/**
 * Distance-based render quality for in-world browsers (client only, does not alter stored resolution).
 */
public final class ScreenLodHelper {
    private ScreenLodHelper() {
    }

    public static double lodFactor(double distanceBlocks) {
        if (!ClientConfig.ScreenLod.enabled)
            return 1.0;

        if (distanceBlocks >= ClientConfig.ScreenLod.farDistance)
            return ClientConfig.ScreenLod.farScale;
        if (distanceBlocks >= ClientConfig.ScreenLod.mediumDistance)
            return ClientConfig.ScreenLod.mediumScale;
        return 1.0;
    }

    public static double distanceToBlockEntity(ScreenBlockEntity be) {
        if (be == null || be.getLevel() == null)
            return 0.0;
        var camera = Minecraft.getInstance().getEntityRenderDispatcher().camera;
        if (camera == null)
            return 0.0;
        Vec3 cam = camera.getPosition();
        var pos = be.getBlockPos();
        Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return cam.distanceTo(center);
    }

    public static double distanceToGroup(LinkedScreenGroup group) {
        if (group == null || group.getOrigin() == null)
            return 0.0;
        double min = Double.MAX_VALUE;
        for (LinkedScreenGroup.Entry entry : group.getEntriesSorted()) {
            if (entry.blockEntity != null)
                min = Math.min(min, distanceToBlockEntity(entry.blockEntity));
        }
        return min == Double.MAX_VALUE ? 0.0 : min;
    }

    public static double combinedQualityScale(ScreenBlockEntity be) {
        if (be == null)
            return ClientConfig.screenQualityScale;
        return ClientConfig.screenQualityScale * lodFactor(distanceToBlockEntity(be));
    }

    public static double combinedQualityScale(LinkedScreenGroup group) {
        return ClientConfig.screenQualityScale * lodFactor(distanceToGroup(group));
    }
}
