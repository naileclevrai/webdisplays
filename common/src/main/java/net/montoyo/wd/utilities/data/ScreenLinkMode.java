package net.montoyo.wd.utilities.data;

public enum ScreenLinkMode {
    JOINED,
    SPACED,
    /** 360° wrap: one image unrolled across N/E/S/W faces (clockwise from south). */
    ROUND,
    /** Same full image on each face of a round link group. */
    ROUND_TILE;

    public boolean isRound() {
        return this == ROUND || this == ROUND_TILE;
    }
}
