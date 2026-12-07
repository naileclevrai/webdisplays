package net.montoyo.wd.utilities.link;

import net.minecraft.core.BlockPos;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.config.CommonConfig;
import net.montoyo.wd.entity.ScreenBlockEntity;
import net.montoyo.wd.utilities.ScreenShape;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.data.ScreenLinkMode;
import net.montoyo.wd.utilities.math.Vector2i;
import net.montoyo.wd.utilities.math.Vector3i;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Layout for round (360°) linked screen groups: four vertical faces around a volume.
 */
public final class RoundScreenHelper {
    /** Clockwise face order when viewed from above: south → west → north → east. */
    public static final BlockSide[] FACE_ORDER = {
            BlockSide.SOUTH, BlockSide.WEST, BlockSide.NORTH, BlockSide.EAST
    };

    public static final class LayoutResult {
        public final Vector2i size;
        public final boolean tileUv;

        LayoutResult(Vector2i size, boolean tileUv) {
            this.size = size;
            this.tileUv = tileUv;
        }
    }

    private RoundScreenHelper() {
    }

    public static int faceIndex(BlockSide side) {
        return switch (side) {
            case SOUTH -> 0;
            case WEST -> 1;
            case NORTH -> 2;
            case EAST -> 3;
            default -> -1;
        };
    }

    public static boolean isHorizontalFace(BlockSide side) {
        return side == BlockSide.NORTH || side == BlockSide.SOUTH
                || side == BlockSide.EAST || side == BlockSide.WEST;
    }

    public static LayoutResult applyRoundLayout(List<LinkedScreenGroup.Entry> entries, ScreenLinkMode mode) {
        EnumMap<BlockSide, List<LinkedScreenGroup.Entry>> byFace = new EnumMap<>(BlockSide.class);
        for (LinkedScreenGroup.Entry entry : entries) {
            BlockSide face = entry.screen.side;
            if (!isHorizontalFace(face))
                continue;
            byFace.computeIfAbsent(face, k -> new ArrayList<>()).add(entry);
        }

        int faceWidth = 1;
        int faceHeight = 1;

        for (BlockSide face : FACE_ORDER) {
            List<LinkedScreenGroup.Entry> faceEntries = byFace.get(face);
            if (faceEntries == null || faceEntries.isEmpty())
                continue;

            computeRawCoords(faceEntries, face);
            computeJoinedLayout(faceEntries);
            faceWidth = Math.max(faceWidth, layoutWidth(faceEntries));
            faceHeight = Math.max(faceHeight, layoutHeight(faceEntries));
        }

        boolean tileUv = mode == ScreenLinkMode.ROUND_TILE;
        for (BlockSide face : FACE_ORDER) {
            List<LinkedScreenGroup.Entry> faceEntries = byFace.get(face);
            if (faceEntries == null)
                continue;

            int fi = faceIndex(face);
            for (LinkedScreenGroup.Entry entry : faceEntries) {
                entry.faceIndex = fi;
                if (!tileUv)
                    entry.offset.x += fi * faceWidth;
            }
        }

        Vector2i size = tileUv
                ? new Vector2i(faceWidth, faceHeight)
                : new Vector2i(faceWidth * 4, faceHeight);
        return new LayoutResult(size, tileUv);
    }

    private static void computeRawCoords(List<LinkedScreenGroup.Entry> faceEntries, BlockSide side) {
        for (LinkedScreenGroup.Entry entry : faceEntries) {
            BlockPos pos = entry.blockEntity.getBlockPos();
            Vector3i shapeOrigin = new Vector3i(pos);
            if (entry.blockEntity.getLevel() != null && CommonConfig.Screen.keepShapeOnChange) {
                Vector3i found = ScreenShape.findConnectedOrigin(
                        entry.blockEntity.getLevel(),
                        pos,
                        entry.screen.side,
                        CommonConfig.Screen.maxScreenSizeX,
                        CommonConfig.Screen.maxScreenSizeY
                );
                if (found != null)
                    shapeOrigin = found;
            }
            entry.rawX = shapeOrigin.x * side.right.x + shapeOrigin.y * side.right.y + shapeOrigin.z * side.right.z;
            entry.rawY = shapeOrigin.x * side.up.x + shapeOrigin.y * side.up.y + shapeOrigin.z * side.up.z;
        }
    }

    private static void computeJoinedLayout(List<LinkedScreenGroup.Entry> entries) {
        TreeMap<Integer, Integer> colWidths = new TreeMap<>();
        TreeMap<Integer, Integer> rowHeights = new TreeMap<>();

        for (LinkedScreenGroup.Entry entry : entries) {
            colWidths.merge(entry.rawX, entry.screen.size.x, Math::max);
            rowHeights.merge(entry.rawY, entry.screen.size.y, Math::max);
        }

        Map<Integer, Integer> packedX = new TreeMap<>();
        Map<Integer, Integer> packedY = new TreeMap<>();
        int cursor = 0;
        for (Map.Entry<Integer, Integer> col : colWidths.entrySet()) {
            packedX.put(col.getKey(), cursor);
            cursor += col.getValue();
        }
        cursor = 0;
        for (Map.Entry<Integer, Integer> row : rowHeights.entrySet()) {
            packedY.put(row.getKey(), cursor);
            cursor += row.getValue();
        }

        for (LinkedScreenGroup.Entry entry : entries) {
            entry.offset.x = packedX.getOrDefault(entry.rawX, 0);
            entry.offset.y = packedY.getOrDefault(entry.rawY, 0);
        }
    }

    private static int layoutWidth(List<LinkedScreenGroup.Entry> entries) {
        int max = 0;
        for (LinkedScreenGroup.Entry entry : entries)
            max = Math.max(max, entry.offset.x + entry.screen.size.x);
        return Math.max(1, max);
    }

    private static int layoutHeight(List<LinkedScreenGroup.Entry> entries) {
        int max = 0;
        for (LinkedScreenGroup.Entry entry : entries)
            max = Math.max(max, entry.offset.y + entry.screen.size.y);
        return Math.max(1, max);
    }

    /**
     * Maps a local hit on one face to group canvas pixels (wrap mode).
     */
    public static void mapRoundHitToGroup(LinkedScreenGroup.Entry entry, double nx, double ny, int screenSizeX,
                                          Vector2i groupSize, Vector2i groupRes, Vector2i dst) {
        double gx = entry.offset.x + nx * screenSizeX;
        double gy = entry.offset.y + ny * entry.screen.size.y;
        dst.x = groupSize.x > 0 ? (int) Math.round(gx / groupSize.x * groupRes.x) : 0;
        dst.y = groupSize.y > 0 ? (int) Math.round(gy / groupSize.y * groupRes.y) : 0;
    }

    /**
     * Maps a local hit to face-local canvas pixels (tile mode).
     */
    public static void mapRoundTileHitToGroup(double nx, double ny, Vector2i groupRes, Vector2i dst) {
        dst.x = (int) Math.round(nx * groupRes.x);
        dst.y = (int) Math.round(ny * groupRes.y);
    }
}
