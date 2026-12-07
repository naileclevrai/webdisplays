package net.montoyo.wd.utilities.link;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.config.CommonConfig;
import net.montoyo.wd.utilities.ScreenBlocks;
import net.montoyo.wd.utilities.ScreenShape;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.math.Vector2i;
import net.montoyo.wd.utilities.math.Vector3i;

import java.util.List;

/**
 * Layout + hit-test pour un écran cylindrique 360° à partir de 4 barres cardinales (sans blocs aux coins).
 */
public final class CylinderScreenHelper {
    /** Segments d'arc par quadrant (maillage uniquement). */
    public static final int SEGMENTS_PER_QUARTER = 16;

    public static final class CylinderParams {
        public double centerX;
        public double centerZ;
        public double radius;
        /** Bas du cylindre (Y monde, inclusif), aligné sur l'origine de forme des barres. */
        public int minY;
        /** Hauteur en blocs (= étendue Y réelle des écrans, sans coupe arbitraire). */
        public int height;
        public int segmentsPerQuarter = SEGMENTS_PER_QUARTER;
        /** Largeur canvas wrap (périmètre) en « blocs ». */
        public int canvasWidth;

        public int totalSegments() {
            return segmentsPerQuarter * 4;
        }
    }

    private CylinderScreenHelper() {
    }

    /**
     * Origine de forme (bas-gauche écran), comme {@link net.montoyo.wd.client.renderers.ScreenRenderer}.
     * Avec keepShapeOnChange le TE peut être n'importe où dans la colonne — pas le bas.
     */
    public static Vector3i shapeOriginOf(LinkedScreenGroup.Entry entry) {
        BlockPos tePos = entry.blockEntity.getBlockPos();
        Vector3i origin = new Vector3i(tePos);
        Level level = entry.blockEntity.getLevel();
        if (level == null || !CommonConfig.Screen.keepShapeOnChange)
            return origin;

        Vector3i found = ScreenShape.findConnectedOrigin(
                level,
                tePos,
                entry.screen.side,
                CommonConfig.Screen.maxScreenSizeX,
                CommonConfig.Screen.maxScreenSizeY
        );
        return found != null ? found : origin;
    }

    /**
     * Étendue Y réelle de la colonne d'écrans au XZ du TE (marche haut/bas).
     * Ne pas utiliser size.y + shapeOrigin : keepShapeOnChange / murs voisins
     * gonflent souvent size et font dépasser le cylindre de plusieurs blocs.
     */
    public static int[] columnWorldYExtent(Level level, BlockPos tePos, int maxScan) {
        int x = tePos.getX();
        int z = tePos.getZ();
        int y0 = tePos.getY();
        int lo = y0;
        int hi = y0;
        int limit = Math.max(1, maxScan);
        BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();

        for (int y = y0 - 1; y >= y0 - limit; y--) {
            bp.set(x, y, z);
            if (!ScreenBlocks.isScreen(level.getBlockState(bp)))
                break;
            lo = y;
        }
        for (int y = y0 + 1; y <= y0 + limit; y++) {
            bp.set(x, y, z);
            if (!ScreenBlocks.isScreen(level.getBlockState(bp)))
                break;
            hi = y;
        }
        return new int[]{lo, hi};
    }

    public static boolean detectCylinder(List<LinkedScreenGroup.Entry> entries, CylinderParams out) {
        if (entries == null || entries.size() != 4 || out == null)
            return false;

        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;

        int maxScan = Math.max(8, CommonConfig.Screen.maxScreenSizeY);

        for (LinkedScreenGroup.Entry entry : entries) {
            if (entry.screen == null || entry.blockEntity == null)
                return false;
            if (!RoundScreenHelper.isHorizontalFace(entry.screen.side))
                return false;
            if (entry.screen.size.x != 1)
                return false;

            // XZ : position de la barre (colonne)
            BlockPos p = entry.blockEntity.getBlockPos();
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ());

            // Y : colonne physique au XZ de la barre (ignore size.y gonflé)
            Level level = entry.blockEntity.getLevel();
            int yLo;
            int yHi;
            if (level != null) {
                int[] extent = columnWorldYExtent(level, p, maxScan);
                yLo = extent[0];
                yHi = extent[1];
            } else {
                Vector3i so = shapeOriginOf(entry);
                yLo = so.y;
                yHi = so.y + entry.screen.side.up.y * (entry.screen.size.y - 1);
                if (yHi < yLo) {
                    int t = yLo;
                    yLo = yHi;
                    yHi = t;
                }
            }
            minY = Math.min(minY, yLo);
            maxY = Math.max(maxY, yHi);
        }

        if (maxX <= minX || maxZ <= minZ)
            return false;

        boolean north = false;
        boolean south = false;
        boolean west = false;
        boolean east = false;

        for (LinkedScreenGroup.Entry entry : entries) {
            BlockPos p = entry.blockEntity.getBlockPos();
            if (p.getZ() == minZ)
                north = true;
            if (p.getZ() == maxZ)
                south = true;
            if (p.getX() == minX)
                west = true;
            if (p.getX() == maxX)
                east = true;
        }

        if (!north || !south || !west || !east)
            return false;

        out.centerX = (minX + maxX + 1) * 0.5;
        out.centerZ = (minZ + maxZ + 1) * 0.5;
        double toOuter = Math.max(out.centerX - minX, out.centerZ - minZ);
        out.radius = Math.max(0.5, toOuter);
        out.minY = minY;
        // Même étendue Y que les faces plates liées : [minY, minY + height)
        out.height = Math.max(1, maxY - minY + 1);
        out.segmentsPerQuarter = SEGMENTS_PER_QUARTER;
        out.canvasWidth = Math.max(8, Math.min(128, (int) Math.round(2.0 * Math.PI * Math.max(out.radius, 1.0))));
        return true;
    }

    public static Vector2i cylinderCanvasSize(CylinderParams params, boolean tile) {
        int perim = params.canvasWidth > 0 ? params.canvasWidth : params.totalSegments();
        int h = Math.max(1, params.height);
        if (tile) {
            int face = Math.max(2, perim / 4);
            return new Vector2i(face, h);
        }
        return new Vector2i(perim, h);
    }

    public static Vector2i cylinderCanvasSize(CylinderParams params) {
        return cylinderCanvasSize(params, false);
    }

    public static void applyCylinderLayout(List<LinkedScreenGroup.Entry> entries, CylinderParams params, boolean tile) {
        Vector2i canvas = cylinderCanvasSize(params, tile);
        int quarter = Math.max(1, canvas.x / (tile ? 1 : 4));
        for (LinkedScreenGroup.Entry entry : entries) {
            if (entry.screen == null || entry.blockEntity == null)
                continue;
            entry.faceIndex = RoundScreenHelper.faceIndex(entry.screen.side);
            entry.offset.x = tile ? 0 : Math.max(0, entry.faceIndex) * quarter;
            entry.offset.y = 0;
        }
    }

    public static void applyCylinderLayout(List<LinkedScreenGroup.Entry> entries, CylinderParams params) {
        applyCylinderLayout(entries, params, false);
    }

    public static void mapCylinderBarHit(int faceIndex, double nx, double ny,
                                           Vector2i groupSize, Vector2i groupRes, Vector2i dst, boolean tile) {
        if (tile) {
            RoundScreenHelper.mapRoundTileHitToGroup(nx, ny, groupRes, dst);
            return;
        }
        if (faceIndex < 0)
            faceIndex = 0;
        double quarter = groupSize.x / 4.0;
        double gx = faceIndex * quarter + nx * quarter;
        double gy = ny * groupSize.y;
        dst.x = groupSize.x > 0 ? (int) Math.round(gx / groupSize.x * groupRes.x) : 0;
        dst.y = groupSize.y > 0 ? (int) Math.round(gy / groupSize.y * groupRes.y) : 0;
    }

    public static void mapCylinderBarHit(LinkedScreenGroup.Entry entry, double nx, double ny,
                                         Vector2i groupSize, Vector2i groupRes, Vector2i dst, boolean tile) {
        int fi = entry != null ? entry.faceIndex : 0;
        if (fi < 0 && entry != null && entry.screen != null)
            fi = RoundScreenHelper.faceIndex(entry.screen.side);
        mapCylinderBarHit(fi, nx, ny, groupSize, groupRes, dst, tile);
    }

    public static BlockSide inwardFaceForColumn(int x, int z, int minX, int maxX, int minZ, int maxZ) {
        if (z == minZ)
            return BlockSide.SOUTH;
        if (z == maxZ)
            return BlockSide.NORTH;
        if (x == minX)
            return BlockSide.EAST;
        if (x == maxX)
            return BlockSide.WEST;
        int cx = (minX + maxX) / 2;
        int cz = (minZ + maxZ) / 2;
        int dx = x - cx;
        int dz = z - cz;
        if (Math.abs(dz) >= Math.abs(dx))
            return dz <= 0 ? BlockSide.SOUTH : BlockSide.NORTH;
        return dx <= 0 ? BlockSide.EAST : BlockSide.WEST;
    }
}
