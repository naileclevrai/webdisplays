package net.montoyo.wd.utilities.link;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.network.PacketDistributor;
import net.montoyo.wd.WebDisplays;
import net.montoyo.wd.client.ClientProxy;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.entity.ScreenBlockEntity;
import net.montoyo.wd.entity.ScreenData;
import net.montoyo.wd.net.WDNetworkRegistry;
import net.montoyo.wd.net.client_bound.S2CMessageScreenUpdate;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.data.Rotation;
import net.montoyo.wd.utilities.data.ScreenLinkMode;
import net.montoyo.wd.utilities.data.ScreenShapeMode;
import net.montoyo.wd.utilities.math.Vector2i;

/**
 * Utilitaires partagés pour les groupes d'écrans liés (côté serveur et client).
 */
public final class LinkedScreenHelper {
    /** Rayon de recherche des écrans partageant un linkId (blocs chargés uniquement). */
    public static final int SEARCH_RADIUS = 256;

    private LinkedScreenHelper() {
    }

    public interface GroupVisitor {
        void accept(ScreenBlockEntity tes, ScreenData scr, BlockSide side);
    }

    public static void forEachInGroup(Level level, BlockPos near, String linkId, BlockSide side, Rotation rotation,
                                      GroupVisitor visitor) {
        forEachInGroup(level, near, linkId, side, rotation, null, visitor);
    }

    public static void forEachInGroup(Level level, BlockPos near, ScreenData ref, GroupVisitor visitor) {
        if (ref == null)
            return;
        forEachInGroup(level, near, ref.linkId, ref.side, ref.rotation, ref.linkMode, visitor);
    }

    public static void forEachInGroup(Level level, BlockPos near, String linkId, BlockSide side, Rotation rotation,
                                      ScreenLinkMode mode, GroupVisitor visitor) {
        if (level == null || near == null || linkId == null || linkId.isEmpty() || visitor == null)
            return;

        boolean crossSide = mode != null && mode.isRound();

        // Client: tracked screens are authoritative (chunk BE maps can miss loaded screens).
        if (level.isClientSide && WebDisplays.PROXY instanceof ClientProxy proxy) {
            for (ScreenBlockEntity tes : proxy.getScreens()) {
                if (tes.getLevel() != level)
                    continue;
                if (!nearEnough(near, tes.getBlockPos()))
                    continue;
                visitMatchingScreens(tes, linkId, side, rotation, crossSide, visitor);
            }
            return;
        }

        int minX = near.getX() - SEARCH_RADIUS;
        int maxX = near.getX() + SEARCH_RADIUS;
        int minY = Math.max(level.getMinBuildHeight(), near.getY() - SEARCH_RADIUS);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, near.getY() + SEARCH_RADIUS);
        int minZ = near.getZ() - SEARCH_RADIUS;
        int maxZ = near.getZ() + SEARCH_RADIUS;

        int minChunkX = minX >> 4;
        int maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4;
        int maxChunkZ = maxZ >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz))
                    continue;

                LevelChunk chunk = level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof ScreenBlockEntity tes))
                        continue;

                    BlockPos pos = be.getBlockPos();
                    if (pos.getX() < minX || pos.getX() > maxX
                            || pos.getY() < minY || pos.getY() > maxY
                            || pos.getZ() < minZ || pos.getZ() > maxZ)
                        continue;

                    visitMatchingScreens(tes, linkId, side, rotation, crossSide, visitor);
                }
            }
        }
    }

    private static boolean nearEnough(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) <= SEARCH_RADIUS
                && Math.abs(a.getY() - b.getY()) <= SEARCH_RADIUS
                && Math.abs(a.getZ() - b.getZ()) <= SEARCH_RADIUS;
    }

    private static void visitMatchingScreens(ScreenBlockEntity tes, String linkId, BlockSide side, Rotation rotation,
                                             boolean crossSide, GroupVisitor visitor) {
        for (int i = 0; i < tes.screenCount(); i++) {
            ScreenData scr = tes.getScreen(i);
            if (scr == null || !linkId.equals(scr.linkId))
                continue;
            if (crossSide) {
                // Round: all horizontal faces with this linkId — rotation must not block grouping.
                if (!RoundScreenHelper.isHorizontalFace(scr.side))
                    continue;
            } else {
                if (scr.side != side || scr.rotation != rotation)
                    continue;
            }
            visitor.accept(tes, scr, scr.side);
        }
    }

    private static boolean matchesGroup(ScreenData ref, ScreenData scr) {
        if (scr == null || ref == null || !ref.linkId.equals(scr.linkId))
            return false;
        if (ref.linkMode != null && ref.linkMode.isRound())
            return RoundScreenHelper.isHorizontalFace(scr.side);
        return scr.side == ref.side && scr.rotation == ref.rotation;
    }

    /**
     * Bind every horizontal face sharing the linkId into the round group (one origin, same mode/rotation).
     * L'expansion géométrique des 4 murs est gérée par {@link RoundRoomHelper#syncFromOrigin}.
     */
    public static void bindRoundGroup(Level level, ScreenBlockEntity originTe, ScreenData originScr) {
        if (level == null || originTe == null || originScr == null
                || !originScr.isLinked() || !originScr.linkOrigin
                || originScr.linkMode == null || !originScr.linkMode.isRound())
            return;

        String linkId = originScr.linkId;
        ScreenLinkMode mode = originScr.linkMode;
        BlockPos near = originTe.getBlockPos();

        forEachInGroup(level, near, linkId, originScr.side, originScr.rotation, mode, (tes, scr, side) -> {
            if (tes == originTe && scr == originScr)
                return;

            boolean changed = scr.linkMode != mode
                    || scr.linkOrigin
                    || scr.rotation != originScr.rotation;

            scr.linkMode = mode;
            scr.linkOrigin = false;
            scr.rotation = originScr.rotation;

            if (!changed)
                return;

            tes.setChanged();
            if (!level.isClientSide) {
                WDNetworkRegistry.INSTANCE.send(
                        PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                        S2CMessageScreenUpdate.link(tes, side, scr.linkId, scr.linkMode, false)
                );
            }
        });
    }

    private interface ScreenEntityVisitor {
        void accept(ScreenBlockEntity tes);
    }

    private static void visitNearbyScreenEntities(Level level, BlockPos near, ScreenEntityVisitor visitor) {
        if (level.isClientSide && WebDisplays.PROXY instanceof ClientProxy proxy) {
            for (ScreenBlockEntity tes : proxy.getScreens()) {
                if (tes.getLevel() != level)
                    continue;
                if (!nearEnough(near, tes.getBlockPos()))
                    continue;
                visitor.accept(tes);
            }
            return;
        }

        int minX = near.getX() - SEARCH_RADIUS;
        int maxX = near.getX() + SEARCH_RADIUS;
        int minY = Math.max(level.getMinBuildHeight(), near.getY() - SEARCH_RADIUS);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, near.getY() + SEARCH_RADIUS);
        int minZ = near.getZ() - SEARCH_RADIUS;
        int maxZ = near.getZ() + SEARCH_RADIUS;
        int minChunkX = minX >> 4;
        int maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4;
        int maxChunkZ = maxZ >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz))
                    continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof ScreenBlockEntity tes))
                        continue;
                    BlockPos pos = be.getBlockPos();
                    if (pos.getX() < minX || pos.getX() > maxX
                            || pos.getY() < minY || pos.getY() > maxY
                            || pos.getZ() < minZ || pos.getZ() > maxZ)
                        continue;
                    visitor.accept(tes);
                }
            }
        }
    }

    /** Sync ROUND / ROUND_TILE (and planar modes) from origin onto every screen sharing the linkId. */
    public static void propagateLinkModeFromOrigin(Level level, ScreenBlockEntity originTe, ScreenData originScr) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;

        if (originScr.linkMode != null && originScr.linkMode.isRound()) {
            bindRoundGroup(level, originTe, originScr);
            return;
        }

        forEachInGroup(level, originTe.getBlockPos(), originScr, (tes, scr, side) -> {
            if (tes == originTe && scr == originScr)
                return;
            boolean modeChanged = scr.linkMode != originScr.linkMode;
            boolean demote = scr.linkOrigin;
            scr.linkMode = originScr.linkMode;
            if (demote)
                scr.linkOrigin = false;
            if (!modeChanged && !demote)
                return;
            tes.setChanged();
            if (!level.isClientSide) {
                WDNetworkRegistry.INSTANCE.send(
                        PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                        S2CMessageScreenUpdate.link(tes, side, scr.linkId, scr.linkMode, scr.linkOrigin)
                );
            }
        });
    }

    public static boolean isLinkedSlave(ScreenData scr) {
        return scr != null && scr.isLinked() && !scr.linkOrigin;
    }

    public static boolean isDiagonalAutoLink(ScreenData scr) {
        return DiagonalCornerHelper.isAutoDiagonalLinkId(scr != null ? scr.linkId : null);
    }

    public static ScreenData getOriginScreen(ClientProxy proxy, ScreenBlockEntity be, ScreenData scr) {
        if (scr == null || !scr.isLinked())
            return scr;
        if (scr.linkOrigin)
            return scr;

        LinkedScreenGroup group = proxy.getLinkedGroup(be, scr);
        if (group != null && group.getOrigin() != null && group.getOrigin().screen != null)
            return group.getOrigin().screen;
        return scr;
    }

    /** Affichage client : le flag peut ne pas être sync sur les slaves — on suit l'origin du groupe. */
    public static boolean isTestPatternVisible(ClientProxy proxy, ScreenBlockEntity be, ScreenData scr) {
        if (scr == null)
            return false;
        if (scr.testPattern)
            return true;
        if (!scr.isLinked() || proxy == null)
            return false;
        ScreenData origin = getOriginScreen(proxy, be, scr);
        return origin != null && origin != scr && origin.testPattern;
    }

    public static void propagateUrlFromOrigin(Level level, ScreenBlockEntity originTe, ScreenData originScr, String url) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;

        forEachInGroup(level, originTe.getBlockPos(), originScr, (tes, scr, side) -> {
                    if (tes == originTe && scr == originScr)
                        return;
                    scr.applyUrl(url);
                    tes.setChanged();
                    if (!level.isClientSide) {
                        WDNetworkRegistry.INSTANCE.send(
                                PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                S2CMessageScreenUpdate.setURL(tes, side, url)
                        );
                    }
                });
    }

    public static void propagateVolumeFromOrigin(Level level, ScreenBlockEntity originTe, ScreenData originScr,
                                                 float volume, boolean autoVolume) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;

        forEachInGroup(level, originTe.getBlockPos(), originScr, (tes, scr, side) -> {
                    if (tes == originTe && scr == originScr)
                        return;
                    scr.volume = volume;
                    scr.autoVolume = autoVolume;
                    tes.setChanged();
                    if (!level.isClientSide) {
                        WDNetworkRegistry.INSTANCE.send(
                                PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                S2CMessageScreenUpdate.volume(tes, side, volume, autoVolume)
                        );
                    }
                });
    }

    public static void propagateResolutionFromOrigin(Level level, ScreenBlockEntity originTe, ScreenData originScr,
                                                     Vector2i resolution) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;

        forEachInGroup(level, originTe.getBlockPos(), originScr, (tes, scr, side) -> {
                    if (tes == originTe && scr == originScr)
                        return;
                    scr.resolution = new Vector2i(resolution.x, resolution.y);
                    tes.setChanged();
                    if (!level.isClientSide) {
                        WDNetworkRegistry.INSTANCE.send(
                                PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                S2CMessageScreenUpdate.setResolution(tes, side, scr.resolution)
                        );
                    }
                });
    }

    /**
     * Quand un panneau rejoint un groupe en slave, copie URL / résolution / volume depuis l'origin existant.
     */
    public static void syncSlaveFromOrigin(Level level, ScreenBlockEntity slaveTe, ScreenData slaveScr) {
        if (level == null || slaveTe == null || slaveScr == null || !slaveScr.isLinked() || slaveScr.linkOrigin)
            return;

        final ScreenBlockEntity[] originTe = {null};
        final ScreenData[] originScr = {null};
        final BlockSide[] originSide = {null};

        GroupVisitor findOrigin = (tes, scr, side) -> {
            if (!scr.linkOrigin)
                return;
            if (originTe[0] == null || comparePos(tes.getBlockPos(), originTe[0].getBlockPos()) < 0) {
                originTe[0] = tes;
                originScr[0] = scr;
                originSide[0] = side;
            }
        };
        forEachInGroup(level, slaveTe.getBlockPos(), slaveScr, findOrigin);
        // Slave may still be JOINED while origin is already ROUND — search across faces.
        if (originTe[0] == null && RoundScreenHelper.isHorizontalFace(slaveScr.side)) {
            forEachInGroup(level, slaveTe.getBlockPos(), slaveScr.linkId, slaveScr.side, slaveScr.rotation,
                    ScreenLinkMode.ROUND, findOrigin);
        }

        if (originTe[0] == null || originScr[0] == null)
            return;

        ScreenBlockEntity oTe = originTe[0];
        ScreenData oScr = originScr[0];
        BlockSide oSide = originSide[0];

        if (slaveScr.linkMode != oScr.linkMode) {
            slaveScr.linkMode = oScr.linkMode;
            if (!level.isClientSide) {
                WDNetworkRegistry.INSTANCE.send(
                        PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, slaveTe.getBlockPos())),
                        S2CMessageScreenUpdate.link(slaveTe, slaveScr.side, slaveScr.linkId, slaveScr.linkMode, false)
                );
            }
        }

        if (oScr.url != null && !oScr.url.equals(slaveScr.url)) {
            slaveScr.applyUrl(oScr.url);
            if (!level.isClientSide) {
                WDNetworkRegistry.INSTANCE.send(
                        PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, slaveTe.getBlockPos())),
                        S2CMessageScreenUpdate.setURL(slaveTe, slaveScr.side, slaveScr.url)
                );
            }
        }

        if (slaveScr.resolution.x != oScr.resolution.x || slaveScr.resolution.y != oScr.resolution.y) {
            slaveScr.resolution = new Vector2i(oScr.resolution.x, oScr.resolution.y);
            if (!level.isClientSide) {
                WDNetworkRegistry.INSTANCE.send(
                        PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, slaveTe.getBlockPos())),
                        S2CMessageScreenUpdate.setResolution(slaveTe, slaveScr.side, slaveScr.resolution)
                );
            }
        }

        if (slaveScr.volume != oScr.volume || slaveScr.autoVolume != oScr.autoVolume) {
            slaveScr.volume = oScr.volume;
            slaveScr.autoVolume = oScr.autoVolume;
            if (!level.isClientSide) {
                WDNetworkRegistry.INSTANCE.send(
                        PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, slaveTe.getBlockPos())),
                        S2CMessageScreenUpdate.volume(slaveTe, slaveScr.side, slaveScr.volume, slaveScr.autoVolume)
                );
            }
        }

        slaveTe.setChanged();
        oTe.setChanged();
    }

    /**
     * Quand l'écran principal d'un groupe est détruit, promeut le panneau restant le plus bas.
     */
    public static void promoteNewOriginOnServer(Level level, BlockPos removedPos, ScreenData removedScr,
                                                ScreenBlockEntity excludeTe, BlockSide excludeSide) {
        if (level == null || level.isClientSide || removedScr == null || !removedScr.isLinked() || !removedScr.linkOrigin)
            return;

        final ScreenBlockEntity[] newOriginTe = {null};
        final ScreenData[] newOriginScr = {null};
        final BlockSide[] newOriginSide = {null};
        final BlockPos[] bestPos = {null};

        forEachInGroup(level, removedPos, removedScr, (tes, scr, side) -> {
                    if (tes == excludeTe && side == excludeSide)
                        return;
                    BlockPos pos = tes.getBlockPos();
                    if (bestPos[0] == null || comparePos(pos, bestPos[0]) < 0) {
                        bestPos[0] = pos;
                        newOriginTe[0] = tes;
                        newOriginScr[0] = scr;
                        newOriginSide[0] = side;
                    }
                });

        if (newOriginTe[0] == null || newOriginScr[0] == null)
            return;

        final ScreenBlockEntity promotedTe = newOriginTe[0];
        final BlockSide promotedSide = newOriginSide[0];

        forEachInGroup(level, removedPos, removedScr, (tes, scr, side) -> {
                    if (tes == excludeTe && side == excludeSide)
                        return;

                    boolean isOrigin = tes == promotedTe && side == promotedSide;
                    if (scr.linkOrigin != isOrigin) {
                        scr.linkOrigin = isOrigin;
                        tes.setChanged();
                        WDNetworkRegistry.INSTANCE.send(
                                PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                S2CMessageScreenUpdate.link(tes, side, scr.linkId, scr.linkMode, isOrigin)
                        );
                    }

                    if (isOrigin) {
                        if (removedScr.url != null && !removedScr.url.equals(scr.url)) {
                            scr.applyUrl(removedScr.url);
                            WDNetworkRegistry.INSTANCE.send(
                                    PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                    S2CMessageScreenUpdate.setURL(tes, side, scr.url)
                            );
                        }
                        if (scr.volume != removedScr.volume || scr.autoVolume != removedScr.autoVolume) {
                            scr.volume = removedScr.volume;
                            scr.autoVolume = removedScr.autoVolume;
                            WDNetworkRegistry.INSTANCE.send(
                                    PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                    S2CMessageScreenUpdate.volume(tes, side, scr.volume, scr.autoVolume)
                            );
                        }
                    }
                    tes.setChanged();
                });
    }

    public static void propagateShapeModeFromOrigin(Level level, ScreenBlockEntity originTe, ScreenData originScr,
                                                  ScreenShapeMode mode) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;

        forEachInGroup(level, originTe.getBlockPos(), originScr, (tes, scr, side) -> {
                    if (tes == originTe && scr == originScr)
                        return;
                    scr.shapeMode = mode;
                    tes.setChanged();
                    if (!level.isClientSide) {
                        WDNetworkRegistry.INSTANCE.send(
                                PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                S2CMessageScreenUpdate.shapeMode(tes, side, mode)
                        );
                    }
                });
    }

    public static void propagateTestPatternFromOrigin(Level level, ScreenBlockEntity originTe, ScreenData originScr,
                                                     boolean enabled) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;

        forEachInGroup(level, originTe.getBlockPos(), originScr, (tes, scr, side) -> {
                    if (tes == originTe && scr == originScr)
                        return;
                    tes.applyTestPatternState(side, enabled);
                    tes.setChanged();
                    if (!level.isClientSide) {
                        WDNetworkRegistry.INSTANCE.send(
                                PacketDistributor.NEAR.with(() -> net.montoyo.wd.block.PeripheralBlock.point(level, tes.getBlockPos())),
                                S2CMessageScreenUpdate.testPattern(tes, side, enabled)
                        );
                    }
                });
    }

    /** Propagation immédiate côté client via les écrans déjà trackés (O(n), pas de scan de chunks). */
    public static void propagateTestPatternClient(ScreenBlockEntity originTe, ScreenData originScr, boolean enabled) {
        if (originTe == null || originScr == null || !originScr.isLinked() || !originScr.linkOrigin)
            return;
        if (!(WebDisplays.PROXY instanceof ClientProxy proxy))
            return;

        for (ScreenBlockEntity be : proxy.getScreens()) {
            if (be.getLevel() == null || be.getLevel() != originTe.getLevel())
                continue;
            for (int i = 0; i < be.screenCount(); i++) {
                ScreenData scr = be.getScreen(i);
                if (!matchesGroup(originScr, scr))
                    continue;
                be.applyTestPatternState(scr.side, enabled);
            }
        }
    }

    private static int comparePos(BlockPos a, BlockPos b) {
        if (a.getX() != b.getX())
            return Integer.compare(a.getX(), b.getX());
        if (a.getY() != b.getY())
            return Integer.compare(a.getY(), b.getY());
        return Integer.compare(a.getZ(), b.getZ());
    }
}
