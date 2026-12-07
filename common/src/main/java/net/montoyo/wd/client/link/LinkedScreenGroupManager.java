package net.montoyo.wd.client.link;

import net.minecraft.resources.ResourceLocation;
import net.montoyo.wd.client.ClientProxy;
import net.montoyo.wd.entity.ScreenBlockEntity;
import net.montoyo.wd.entity.ScreenData;
import net.montoyo.wd.utilities.data.BlockSide;
import net.montoyo.wd.utilities.data.Rotation;
import net.montoyo.wd.utilities.data.ScreenLinkMode;
import net.montoyo.wd.utilities.link.RoundScreenHelper;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class LinkedScreenGroupManager {
    public static final class LinkedScreenKey {
        public final String id;
        public final ResourceLocation dimension;
        /** Null when {@link #crossSide} — round groups span N/E/S/W. */
        public final BlockSide side;
        public final Rotation rotation;
        public final boolean crossSide;

        public LinkedScreenKey(String id, ResourceLocation dimension, BlockSide side, Rotation rotation) {
            this(id, dimension, side, rotation, false);
        }

        public LinkedScreenKey(String id, ResourceLocation dimension, BlockSide side, Rotation rotation, boolean crossSide) {
            this.id = id;
            this.dimension = dimension;
            this.side = side;
            this.rotation = rotation;
            this.crossSide = crossSide;
        }

        public static LinkedScreenKey forScreen(String id, ResourceLocation dimension, BlockSide side,
                                                Rotation rotation, ScreenLinkMode mode) {
            return forScreen(id, dimension, side, rotation, mode, false);
        }

        public static LinkedScreenKey forScreen(String id, ResourceLocation dimension, BlockSide side,
                                                Rotation rotation, ScreenLinkMode mode, boolean forceCross) {
            boolean cross = forceCross || (mode != null && mode.isRound());
            // Round groups ignore per-face rotation so N/E/S/W always share one canvas.
            return new LinkedScreenKey(id, dimension, cross ? null : side, cross ? null : rotation, cross);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o)
                return true;
            if (!(o instanceof LinkedScreenKey))
                return false;
            LinkedScreenKey other = (LinkedScreenKey) o;
            if (crossSide != other.crossSide)
                return false;
            if (!Objects.equals(id, other.id) || !Objects.equals(dimension, other.dimension))
                return false;
            if (crossSide)
                return true;
            return side == other.side && rotation == other.rotation;
        }

        @Override
        public int hashCode() {
            if (crossSide)
                return Objects.hash(id, dimension, Boolean.TRUE);
            return Objects.hash(id, dimension, side, rotation, Boolean.FALSE);
        }
    }

    private final HashMap<LinkedScreenKey, LinkedScreenGroup> groups = new HashMap<>();
    private boolean dirty = true;

    public void markDirty() {
        dirty = true;
    }

    public void rebuildIfDirty(ClientProxy proxy) {
        if (dirty)
            rebuild(proxy);
    }

    public void rebuild(ClientProxy proxy) {
        if (dirty) {
            dirty = false;
            groups.clear();

            // linkId+dimension that must form a cross-side round group
            Set<String> roundKeys = new HashSet<>();
            for (ScreenBlockEntity be : proxy.getScreens()) {
                if (be.getLevel() == null)
                    continue;
                ResourceLocation dimension = be.getLevel().dimension().location();
                for (int i = 0; i < be.screenCount(); i++) {
                    ScreenData scr = be.getScreen(i);
                    if (scr == null || !scr.isLinked() || scr.linkMode == null || !scr.linkMode.isRound())
                        continue;
                    if (!RoundScreenHelper.isHorizontalFace(scr.side))
                        continue;
                    roundKeys.add(roundKey(scr.linkId, dimension));
                }
            }

            for (ScreenBlockEntity be : proxy.getScreens()) {
                if (be.getLevel() == null)
                    continue;

                ResourceLocation dimension = be.getLevel().dimension().location();
                for (int i = 0; i < be.screenCount(); i++) {
                    ScreenData scr = be.getScreen(i);
                    if (scr == null || !scr.isLinked())
                        continue;

                    boolean forceCross = RoundScreenHelper.isHorizontalFace(scr.side)
                            && roundKeys.contains(roundKey(scr.linkId, dimension));
                    LinkedScreenKey key = LinkedScreenKey.forScreen(scr.linkId, dimension, scr.side, scr.rotation, scr.linkMode, forceCross);
                    LinkedScreenGroup group = groups.computeIfAbsent(key, LinkedScreenGroup::new);
                    group.add(be, scr);
                }
            }

            for (LinkedScreenGroup group : groups.values()) {
                group.buildLayout();
                if (group.isRoundLayout() && group.getOrigin() != null && group.getOrigin().screen != null) {
                    ScreenLinkMode originMode = group.getOrigin().screen.linkMode;
                    Rotation originRot = group.getOrigin().screen.rotation;
                    for (LinkedScreenGroup.Entry entry : group.getEntriesSorted()) {
                        if (entry.screen == null)
                            continue;
                        if (entry.screen.linkMode != originMode)
                            entry.screen.linkMode = originMode;
                        if (entry.screen.rotation != originRot)
                            entry.screen.rotation = originRot;
                    }
                }
            }
            markAllGroupsNeedBrowserSync();
        }

        for (LinkedScreenGroup group : groups.values()) {
            group.refreshLodIfNeeded();
            group.syncBrowsersIfNeeded(proxy);
        }
    }

    private static String roundKey(String linkId, ResourceLocation dimension) {
        return linkId + "|" + dimension;
    }

    public void markAllGroupsNeedBrowserSync() {
        for (LinkedScreenGroup group : groups.values())
            group.markNeedsBrowserSync();
    }

    public LinkedScreenGroup getGroup(ScreenBlockEntity be, ScreenData scr) {
        if (be == null || scr == null || !scr.isLinked() || be.getLevel() == null)
            return null;

        ResourceLocation dimension = be.getLevel().dimension().location();
        LinkedScreenKey key = LinkedScreenKey.forScreen(scr.linkId, dimension, scr.side, scr.rotation, scr.linkMode);
        LinkedScreenGroup group = groups.get(key);
        if (group != null)
            return group;

        if (RoundScreenHelper.isHorizontalFace(scr.side)) {
            LinkedScreenKey cross = LinkedScreenKey.forScreen(scr.linkId, dimension, scr.side, scr.rotation, ScreenLinkMode.ROUND);
            return groups.get(cross);
        }
        return null;
    }

    public Collection<LinkedScreenGroup> getGroups() {
        return groups.values();
    }

    public void clear() {
        groups.clear();
    }
}
