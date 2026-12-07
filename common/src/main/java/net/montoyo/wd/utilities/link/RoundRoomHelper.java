package net.montoyo.wd.utilities.link;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.montoyo.wd.block.ScreenBlock;
import net.montoyo.wd.config.CommonConfig;
import net.montoyo.wd.entity.ScreenBlockEntity;
import net.montoyo.wd.entity.ScreenData;
import net.montoyo.wd.utilities.Log;
import net.montoyo.wd.utilities.ScreenBlocks;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.data.ScreenLinkMode;
import net.montoyo.wd.utilities.math.Vector2i;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Lie 4 barres cardinales en groupe ROUND — rendu cylindrique MCEF côté client, sans poser de blocs.
 */
public final class RoundRoomHelper {
    private static final String AUTO_PREFIX = "round:";
    private static final int SCAN_RADIUS = 48;
    private static final ThreadLocal<Boolean> SYNCING = ThreadLocal.withInitial(() -> false);

    private static final class ColumnInfo {
        final int x;
        final int z;
        final int minY;
        final int maxY;

        ColumnInfo(int x, int z, int minY, int maxY) {
            this.x = x;
            this.z = z;
            this.minY = minY;
            this.maxY = maxY;
        }

        int height() {
            return maxY - minY + 1;
        }
    }

    private RoundRoomHelper() {
    }

    public static boolean isAutoRoundLinkId(@Nullable String linkId) {
        return linkId != null && linkId.startsWith(AUTO_PREFIX);
    }

    public static boolean tryActivate(Level world, BlockPos placedOrClicked, @Nullable Player player) {
        if (world.isClientSide || SYNCING.get())
            return false;
        if (!ScreenBlocks.isScreen(world.getBlockState(placedOrClicked)))
            return false;

        Room room = detectRoom(world, placedOrClicked);
        if (room == null || !roomFitsConfig(room))
            return false;

        String linkId = AUTO_PREFIX + room.minX + ':' + room.minY + ':' + room.minZ
                + ':' + room.maxX + ':' + room.maxY + ':' + room.maxZ;

        SYNCING.set(true);
        try {
            return applyRoom(world, player, room, linkId, ScreenLinkMode.ROUND, null, null);
        } finally {
            SYNCING.set(false);
        }
    }

    public static void syncFromOrigin(Level world, ScreenBlockEntity originTe, ScreenData originScr) {
        if (world == null || world.isClientSide || SYNCING.get())
            return;
        if (originTe == null || originScr == null)
            return;
        if (!originScr.isLinked() || !originScr.linkOrigin
                || originScr.linkMode == null || !originScr.linkMode.isRound())
            return;

        SYNCING.set(true);
        try {
            Room room = detectRoomFromLink(world, originTe, originScr);
            if (room == null)
                room = detectRoom(world, originTe.getBlockPos());
            if (room == null || !roomFitsConfig(room))
                return;

            applyRoom(world, null, room, originScr.linkId, originScr.linkMode,
                    originScr.url, originScr.resolution);
        } finally {
            SYNCING.set(false);
        }
    }

    private static boolean roomFitsConfig(Room room) {
        return room.width() <= CommonConfig.Screen.maxScreenSizeX
                && room.depth() <= CommonConfig.Screen.maxScreenSizeX
                && room.height() <= CommonConfig.Screen.maxScreenSizeY
                && room.width() >= 2
                && room.depth() >= 2
                && room.height() >= 1;
    }

    /** Lie les 4 barres existantes (1 bloc de large) — pas de blocs supplémentaires. */
    private static boolean applyRoom(Level world, @Nullable Player player, Room room,
                                     String linkId, ScreenLinkMode mode,
                                     @Nullable String keepUrl, @Nullable Vector2i keepRes) {
        List<ColumnInfo> columns = collectColumnsInBounds(world,
                room.minX, room.maxX, room.minZ, room.maxZ, room.minY, room.maxY);

        ColumnInfo north = pickEdgeColumn(columns, room, Edge.NORTH);
        ColumnInfo south = pickEdgeColumn(columns, room, Edge.SOUTH);
        ColumnInfo west = pickEdgeColumn(columns, room, Edge.WEST);
        ColumnInfo east = pickEdgeColumn(columns, room, Edge.EAST);

        if (north == null || south == null || west == null || east == null)
            return false;

        Log.info("Round cylinder link at %s link=%s footprint %dx%d height %d",
                room.originLabel(), linkId, room.width(), room.depth(), room.height());

        ScreenBlockEntity teN = linkBar(world, player, north, room, linkId, mode, false);
        ScreenBlockEntity teS = linkBar(world, player, south, room, linkId, mode, false);
        ScreenBlockEntity teW = linkBar(world, player, west, room, linkId, mode, false);
        ScreenBlockEntity teE = linkBar(world, player, east, room, linkId, mode, false);

        ScreenBlockEntity originTe = teW != null ? teW : (teN != null ? teN : (teS != null ? teS : teE));
        BlockSide originSide = teW != null ? BlockSide.EAST
                : (teN != null ? BlockSide.SOUTH : (teS != null ? BlockSide.NORTH : BlockSide.WEST));

        if (originTe == null)
            return false;

        ScreenData originScr = originTe.getScreen(originSide);
        if (originScr == null)
            return false;

        if (!originScr.linkOrigin)
            originTe.setLink(originSide, linkId, mode, true);

        if (keepUrl != null && !keepUrl.isEmpty())
            originScr.applyUrl(keepUrl);
        if (keepRes != null && keepRes.x > 0 && keepRes.y > 0)
            originScr.resolution = new Vector2i(keepRes.x, keepRes.y);

        LinkedScreenHelper.bindRoundGroup(world, originTe, originScr);
        LinkedScreenHelper.propagateUrlFromOrigin(world, originTe, originScr, originScr.url);
        LinkedScreenHelper.propagateResolutionFromOrigin(world, originTe, originScr, originScr.resolution);
        return true;
    }

    private enum Edge { NORTH, SOUTH, WEST, EAST }

    @Nullable
    private static ColumnInfo pickEdgeColumn(List<ColumnInfo> columns, Room room, Edge edge) {
        int cx = (room.minX + room.maxX) / 2;
        int cz = (room.minZ + room.maxZ) / 2;
        ColumnInfo best = null;
        int bestDist = Integer.MAX_VALUE;

        for (ColumnInfo c : columns) {
            boolean onEdge = switch (edge) {
                case NORTH -> c.z == room.minZ;
                case SOUTH -> c.z == room.maxZ;
                case WEST -> c.x == room.minX;
                case EAST -> c.x == room.maxX;
            };
            if (!onEdge)
                continue;

            int dist = switch (edge) {
                case NORTH, SOUTH -> Math.abs(c.x - cx);
                case WEST, EAST -> Math.abs(c.z - cz);
            };
            if (dist < bestDist) {
                bestDist = dist;
                best = c;
            }
        }
        return best;
    }

    @Nullable
    private static ScreenBlockEntity linkBar(Level world, @Nullable Player player, ColumnInfo bar, Room room,
                                             String linkId, ScreenLinkMode mode, boolean origin) {
        BlockPos pos = new BlockPos(bar.x, bar.minY, bar.z);
        if (!ScreenBlocks.isScreen(world.getBlockState(pos)))
            return null;

        BlockSide inward = CylinderScreenHelper.inwardFaceForColumn(
                bar.x, bar.z, room.minX, room.maxX, room.minZ, room.maxZ);

        ScreenBlockEntity te = ensureTileEntity(world, pos);
        Vector2i size = new Vector2i(1, bar.height());
        ScreenData existing = te.getScreen(inward);

        if (existing == null) {
            te.addScreen(inward, size, null, player, true);
        } else if (existing.size.x != 1 || existing.size.y != bar.height()) {
            te.setSize(inward, size);
        }

        te.setLink(inward, linkId, mode, origin);
        return te;
    }

    @Nullable
    private static Room detectRoomFromLink(Level world, ScreenBlockEntity originTe, ScreenData originScr) {
        Room physical = detectRoom(world, originTe.getBlockPos());
        if (physical != null)
            return physical;
        return null;
    }

    @Nullable
    private static Room detectRoom(Level world, BlockPos around) {
        List<ColumnInfo> columns = collectColumns(world, around);
        // Exactement 4 barres — évite de voler l'activation des grands murs d'écrans
        if (columns.size() != 4)
            return null;

        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (ColumnInfo c : columns) {
            minX = Math.min(minX, c.x);
            maxX = Math.max(maxX, c.x);
            minY = Math.min(minY, c.minY);
            maxY = Math.max(maxY, c.maxY);
            minZ = Math.min(minZ, c.z);
            maxZ = Math.max(maxZ, c.z);
        }

        return roomFromColumns(columns, minX, maxX, minY, maxY, minZ, maxZ);
    }

    @Nullable
    private static Room roomFromColumns(List<ColumnInfo> columns,
                                        int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        if (maxX <= minX || maxZ <= minZ)
            return null;

        // Chaque colonne doit être sur le bord du rectangle (pas de pilier intérieur)
        boolean north = false, south = false, west = false, east = false;
        for (ColumnInfo c : columns) {
            boolean onN = c.z == minZ;
            boolean onS = c.z == maxZ;
            boolean onW = c.x == minX;
            boolean onE = c.x == maxX;
            if (!onN && !onS && !onW && !onE)
                return null;
            if (onN) north = true;
            if (onS) south = true;
            if (onW) west = true;
            if (onE) east = true;
        }

        if (!north || !south || !west || !east)
            return null;

        return new Room(minX, maxX, minY, maxY, minZ, maxZ);
    }

    private static List<ColumnInfo> collectColumns(Level world, BlockPos around) {
        int maxH = CommonConfig.Screen.maxScreenSizeY;
        int maxSpan = Math.min(SCAN_RADIUS, Math.max(CommonConfig.Screen.maxScreenSizeX, 2));
        List<ColumnInfo> out = new ArrayList<>();

        for (int dx = -maxSpan; dx <= maxSpan; dx++) {
            for (int dz = -maxSpan; dz <= maxSpan; dz++) {
                int x = around.getX() + dx;
                int z = around.getZ() + dz;
                int colMinY = Integer.MAX_VALUE;
                int colMaxY = Integer.MIN_VALUE;
                boolean any = false;
                for (int dy = -maxH; dy <= maxH; dy++) {
                    BlockPos p = new BlockPos(x, around.getY() + dy, z);
                    if (!ScreenBlocks.isScreen(world.getBlockState(p)))
                        continue;
                    any = true;
                    colMinY = Math.min(colMinY, p.getY());
                    colMaxY = Math.max(colMaxY, p.getY());
                }
                if (any)
                    out.add(new ColumnInfo(x, z, colMinY, colMaxY));
            }
        }
        return out;
    }

    private static List<ColumnInfo> collectColumnsInBounds(Level world,
                                                           int minX, int maxX, int minZ, int maxZ,
                                                           int minY, int maxY) {
        List<ColumnInfo> out = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                int colMinY = Integer.MAX_VALUE;
                int colMaxY = Integer.MIN_VALUE;
                boolean any = false;
                for (int y = minY; y <= maxY; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!ScreenBlocks.isScreen(world.getBlockState(p)))
                        continue;
                    any = true;
                    colMinY = Math.min(colMinY, y);
                    colMaxY = Math.max(colMaxY, y);
                }
                if (any)
                    out.add(new ColumnInfo(x, z, colMinY, colMaxY));
            }
        }
        return out;
    }

    private static ScreenBlockEntity ensureTileEntity(Level world, BlockPos bp) {
        BlockEntity be = world.getBlockEntity(bp);
        if (be instanceof ScreenBlockEntity te)
            return te;

        BlockState state = world.getBlockState(bp);
        world.setBlockAndUpdate(bp, state.setValue(ScreenBlock.hasTE, true));
        return (ScreenBlockEntity) world.getBlockEntity(bp);
    }

    private static final class Room {
        final int minX, maxX, minY, maxY, minZ, maxZ;

        Room(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
            this.minX = minX;
            this.maxX = maxX;
            this.minY = minY;
            this.maxY = maxY;
            this.minZ = minZ;
            this.maxZ = maxZ;
        }

        int width() {
            return maxX - minX + 1;
        }

        int depth() {
            return maxZ - minZ + 1;
        }

        int height() {
            return maxY - minY + 1;
        }

        String originLabel() {
            return minX + "," + minY + "," + minZ;
        }
    }
}
