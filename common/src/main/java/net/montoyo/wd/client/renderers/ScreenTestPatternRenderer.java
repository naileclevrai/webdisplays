package net.montoyo.wd.client.renderers;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.FormattedCharSequence;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.entity.ScreenData;
import net.montoyo.wd.utilities.ScreenShape;
import net.montoyo.wd.utilities.data.ScreenPieceType;
import net.montoyo.wd.utilities.data.ScreenShapeMode;
import net.montoyo.wd.utilities.link.DiagonalCornerHelper;
import net.montoyo.wd.utilities.math.Vector2i;

/**
 * Procedural broadcast-style test pattern rendered directly on screen faces (no browser texture).
 */
public final class ScreenTestPatternRenderer {
    private static final float[] BAR_R = {1f, 1f, 0f, 0f, 0f, 1f, 1f};
    private static final float[] BAR_G = {0f, 1f, 1f, 1f, 0f, 0f, 1f};
    private static final float[] BAR_B = {0f, 0f, 0f, 1f, 1f, 1f, 1f};
    private static final int CURVE_STEPS = 6;
    private static final float CURVE_RADIUS = 0.42f;

    private ScreenTestPatternRenderer() {
    }

    public static void render(PoseStack poseStack, Tesselator tesselator, BufferBuilder builder,
                              ScreenShape.Data shape, ScreenData scr, float sw, float sh,
                              float unitX, float unitY, Vector2i groupOffset,
                              MultiBufferSource bufferSource, Font font, int packedLight,
                              ScreenShapeMode renderShapeMode, int curvedEdgeMask,
                              boolean diagonalLayout, boolean rotateGeometry,
                              LinkedScreenGroup.Entry groupEntry, Vector2i groupSize) {
        long time = System.currentTimeMillis();
        float scanY = (time % 4000L) / 4000f;
        float faceW = sw * 2f;
        float faceH = sh * 2f;

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);

        for (int y = 0; y < scr.size.y; y++) {
            for (int x = 0; x < scr.size.x; x++) {
                if (!shape.hasBlock(x, y))
                    continue;

                float x0 = -sw + unitX * x;
                float x1 = x0 + unitX;
                float y0 = -sh + unitY * y;
                float y1 = y0 + unitY;

                if (curvedEdgeMask != 0)
                    renderCellPatternCurved(builder, poseStack, shape.getPiece(x, y), 0.505f,
                            x0, x1, y0, y1, sw, sh, faceW, faceH, scanY, curvedEdgeMask, x, y, scr.size.x, scr.size.y,
                            diagonalLayout, groupEntry, groupSize, x, y);
                else
                    renderCellPattern(builder, poseStack, shape.getPiece(x, y), 0.505f,
                            x0, x1, y0, y1, sw, sh, faceW, faceH, scanY,
                            diagonalLayout, groupEntry, groupSize, x, y);
            }
        }
        tesselator.end();

        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        if (!diagonalLayout)
            drawCrosshair(builder, poseStack, 0.506f, sw, sh);
        tesselator.end();

        drawLabels(poseStack, bufferSource, font, packedLight, scr, sw, sh, groupOffset, diagonalLayout, rotateGeometry);
    }

    public static void renderDiagonalCellPattern(BufferBuilder builder, PoseStack poseStack, ScreenPieceType piece,
                                                   float z, float x0, float x1, float y0, float y1,
                                                   float sw, float sh, float faceW, float faceH, float scanY,
                                                   LinkedScreenGroup.Entry groupEntry, Vector2i groupSize,
                                                   int cellX, int cellY) {
        renderCellPattern(builder, poseStack, piece, z, x0, x1, y0, y1, sw, sh, faceW, faceH, scanY,
                true, groupEntry, groupSize, cellX, cellY);
    }

    public static void renderDiagonalLabels(PoseStack poseStack, MultiBufferSource bufferSource, Font font,
                                            int packedLight, ScreenData scr, float sw, float sh) {
        drawLabels(poseStack, bufferSource, font, packedLight, scr, sw, sh, null, true, true);
    }

    private static void renderCellPattern(BufferBuilder builder, PoseStack poseStack, ScreenPieceType piece,
                                          float z, float x0, float x1, float y0, float y1,
                                          float sw, float sh, float faceW, float faceH, float scanY,
                                          boolean diagonalLayout, LinkedScreenGroup.Entry groupEntry, Vector2i groupSize,
                                          int cellX, int cellY) {
        int steps = 4;
        for (int sy = 0; sy < steps; sy++) {
            for (int sx = 0; sx < steps; sx++) {
                float lx0 = x0 + (x1 - x0) * sx / steps;
                float lx1 = x0 + (x1 - x0) * (sx + 1) / steps;
                float ly0 = y0 + (y1 - y0) * sy / steps;
                float ly1 = y0 + (y1 - y0) * (sy + 1) / steps;

                float nx;
                float ny;
                if (diagonalLayout && groupEntry != null && groupSize != null) {
                    float subX = ((lx0 + lx1) * 0.5f + sw) / faceW * Math.max(1, groupEntry.screen.size.x);
                    float subY = ((ly0 + ly1) * 0.5f + sh) / faceH * Math.max(1, groupEntry.screen.size.y);
                    float gx = DiagonalCornerHelper.diagonalGlobalX(groupEntry.chainIndex, groupEntry.screen.size.x,
                            cellX, cellY, groupEntry.screen.size.y) + (subX - cellX);
                    float gy = cellY + (subY - cellY);
                    nx = gx / Math.max(1, groupSize.x);
                    ny = gy / Math.max(1, groupSize.y);
                } else if (groupEntry != null && groupSize != null) {
                    float subFracX = (x1 - x0) > 0.0001f ? ((lx0 + lx1) * 0.5f - x0) / (x1 - x0) : 0.5f;
                    float subFracY = (y1 - y0) > 0.0001f ? ((ly0 + ly1) * 0.5f - y0) / (y1 - y0) : 0.5f;
                    float gx = groupEntry.offset.x + cellX + subFracX;
                    float gy = groupEntry.offset.y + cellY + subFracY;
                    nx = gx / Math.max(1, groupSize.x);
                    ny = gy / Math.max(1, groupSize.y);
                } else {
                    nx = (lx0 + lx1) * 0.5f + sw;
                    ny = (ly0 + ly1) * 0.5f + sh;
                    nx /= faceW;
                    ny /= faceH;
                }

                float[] rgb = samplePattern(nx, ny, scanY);
                addColorCell(builder, poseStack, piece, z, lx0, lx1, ly0, ly1, rgb[0], rgb[1], rgb[2]);
            }
        }
    }

    private static void renderCellPatternCurved(BufferBuilder builder, PoseStack poseStack, ScreenPieceType piece,
                                                float z, float x0, float x1, float y0, float y1,
                                                float sw, float sh, float faceW, float faceH, float scanY,
                                                int edgeMask, int cellX, int cellY, int sizeX, int sizeY,
                                                boolean diagonalLayout, LinkedScreenGroup.Entry groupEntry,
                                                Vector2i groupSize, int gridX, int gridY) {
        boolean roundTR = (edgeMask & DiagonalCornerHelper.ROUND_TR) != 0 && cellX == sizeX - 1 && cellY == sizeY - 1;
        boolean roundTL = (edgeMask & DiagonalCornerHelper.ROUND_TL) != 0 && cellX == 0 && cellY == sizeY - 1;
        boolean roundBR = (edgeMask & DiagonalCornerHelper.ROUND_BR) != 0 && cellX == sizeX - 1 && cellY == 0;
        boolean roundBL = (edgeMask & DiagonalCornerHelper.ROUND_BL) != 0 && cellX == 0 && cellY == 0;

        if (!roundTR && !roundTL && !roundBR && !roundBL) {
            renderCellPattern(builder, poseStack, piece, z, x0, x1, y0, y1, sw, sh, faceW, faceH, scanY,
                    diagonalLayout, groupEntry, groupSize, gridX, gridY);
            return;
        }

        for (int sy = 0; sy < CURVE_STEPS; sy++) {
            for (int sx = 0; sx < CURVE_STEPS; sx++) {
                float fx0 = (float) sx / CURVE_STEPS;
                float fx1 = (float) (sx + 1) / CURVE_STEPS;
                float fy0 = (float) sy / CURVE_STEPS;
                float fy1 = (float) (sy + 1) / CURVE_STEPS;
                float cx = (fx0 + fx1) * 0.5f;
                float cy = (fy0 + fy1) * 0.5f;
                if (!isCurvedSubcellVisible(cx, cy, roundTL, roundTR, roundBL, roundBR))
                    continue;

                float lx0 = x0 + (x1 - x0) * fx0;
                float lx1 = x0 + (x1 - x0) * fx1;
                float ly0 = y0 + (y1 - y0) * fy0;
                float ly1 = y0 + (y1 - y0) * fy1;
                renderCellPattern(builder, poseStack, piece, z, lx0, lx1, ly0, ly1, sw, sh, faceW, faceH, scanY,
                        diagonalLayout, groupEntry, groupSize, gridX, gridY);
            }
        }
    }

    private static boolean isCurvedSubcellVisible(float fx, float fy, boolean tl, boolean tr, boolean bl, boolean br) {
        float r2 = CURVE_RADIUS * CURVE_RADIUS;
        if (tr && dist2(fx, fy, 1f, 1f) < r2)
            return false;
        if (br && dist2(fx, fy, 1f, 0f) < r2)
            return false;
        if (tl && dist2(fx, fy, 0f, 1f) < r2)
            return false;
        if (bl && dist2(fx, fy, 0f, 0f) < r2)
            return false;
        return true;
    }

    private static float dist2(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return dx * dx + dy * dy;
    }

    /** Sample broadcast test-pattern color at normalized UV (0..1). */
    public static float[] samplePattern(float nx, float ny, float scanY) {
        float r, g, b;

        if (nx < 0.11f) {
            int band = (int) (ny * 7f) % 7;
            if (band < 0) band = 0;
            r = BAR_R[band];
            g = BAR_G[band];
            b = BAR_B[band];
        } else if (nx > 0.89f) {
            float gray = 1f - ny;
            r = g = b = gray;
        } else if (nx < 0.16f && ny > 0.84f) {
            float t = (nx / 0.16f + (1f - ny) / 0.16f) * 0.5f;
            r = g = b = t;
        } else {
            int gx = (int) (nx * 16f);
            int gy = (int) (ny * 9f);
            boolean dark = ((gx + gy) & 1) == 0;
            r = dark ? 0.12f : 0.22f;
            g = dark ? 0.12f : 0.22f;
            b = dark ? 0.14f : 0.24f;
        }

        if (Math.abs(ny - scanY) < 0.012f) {
            r = g = b = 1f;
        }

        return new float[]{r, g, b};
    }

    private static void drawCrosshair(BufferBuilder builder, PoseStack poseStack, float z, float sw, float sh) {
        float t = Math.min(sw, sh) * 0.004f;
        float cr = 0.85f, cg = 0.85f, cb = 0.85f;

        addColorQuad(builder, poseStack, z, -sw, -t, sw, t, cr, cg, cb);
        addColorQuad(builder, poseStack, z, -t, -sh, t, sh, cr, cg, cb);

        float radius = Math.min(sw, sh) * 0.55f;
        int segments = 32;
        for (int i = 0; i < segments; i++) {
            float a0 = (float) (2 * Math.PI * i / segments);
            float a1 = (float) (2 * Math.PI * (i + 1) / segments);
            float x0 = (float) Math.cos(a0) * radius;
            float y0 = (float) Math.sin(a0) * radius;
            float x1 = (float) Math.cos(a1) * radius;
            float y1 = (float) Math.sin(a1) * radius;
            builder.vertex(poseStack.last().pose(), 0, 0, z).color(cr, cg, cb, 1f).endVertex();
            builder.vertex(poseStack.last().pose(), x0, y0, z).color(cr, cg, cb, 1f).endVertex();
            builder.vertex(poseStack.last().pose(), x1, y1, z).color(cr, cg, cb, 1f).endVertex();
        }
    }

    private static void drawLabels(PoseStack poseStack, MultiBufferSource bufferSource, Font font,
                                 int packedLight, ScreenData scr, float sw, float sh, Vector2i groupOffset,
                                 boolean diagonalLayout, boolean rotateGeometry) {
        String role;
        if (scr.isLinked()) {
            if (diagonalLayout)
                role = scr.linkOrigin
                        ? I18n.get("webdisplays.testpattern.role.diagonal.master")
                        : I18n.get("webdisplays.testpattern.role.diagonal.slave");
            else
                role = scr.linkOrigin
                        ? I18n.get("webdisplays.testpattern.role.master")
                        : I18n.get("webdisplays.testpattern.role.slave");
        } else {
            role = I18n.get("webdisplays.testpattern.role.screen");
        }

        String resolution = scr.resolution.x + " x " + scr.resolution.y;
        String blocks = I18n.get("webdisplays.testpattern.blocks", scr.size.x, scr.size.y);
        String offset = (scr.isLinked() && groupOffset != null && !diagonalLayout)
                ? "@" + groupOffset.x + "," + groupOffset.y
                : null;

        poseStack.pushPose();
        float textScale = Math.min(sw, sh) * 0.045f;
        poseStack.translate(0, 0, 0.508f);
        if (rotateGeometry && scr.rotation != null)
            poseStack.mulPose(Axis.ZP.rotationDegrees(scr.rotation.angle));
        poseStack.scale(textScale, -textScale, textScale);

        int y = -14;
        drawCenteredLine(font, poseStack, bufferSource, packedLight, role, y, 0xFFFFFFFF);
        y += 12;
        drawCenteredLine(font, poseStack, bufferSource, packedLight, resolution, y, 0xFFCCCCCC);
        y += 12;
        drawCenteredLine(font, poseStack, bufferSource, packedLight, blocks, y, 0xFFAAAAAA);
        if (offset != null) {
            y += 12;
            drawCenteredLine(font, poseStack, bufferSource, packedLight, offset, y, 0xFF888888);
        }

        poseStack.popPose();
    }

    private static void drawCenteredLine(Font font, PoseStack poseStack, MultiBufferSource bufferSource,
                                       int packedLight, String text, int y, int color) {
        FormattedCharSequence seq = FormattedCharSequence.forward(text, net.minecraft.network.chat.Style.EMPTY);
        float w = font.width(seq);
        font.drawInBatch(seq, -w * 0.5f, y, color, false, poseStack.last().pose(),
                bufferSource, Font.DisplayMode.POLYGON_OFFSET, 0, packedLight);
    }

    private static void addColorCell(BufferBuilder builder, PoseStack poseStack, ScreenPieceType piece,
                                   float z, float x0, float x1, float y0, float y1,
                                   float r, float g, float b) {
        switch (piece) {
            case FULL -> addColorQuad(builder, poseStack, z, x0, y0, x1, y1, r, g, b);
            case HALF_BOTTOM -> {
                float ym = (y0 + y1) * 0.5f;
                addColorTriangle(builder, poseStack, z, x0, y0, x1, y0, x1, ym, r, g, b);
                addColorTriangle(builder, poseStack, z, x0, y0, x1, ym, x0, ym, r, g, b);
            }
            case HALF_TOP -> {
                float ym = (y0 + y1) * 0.5f;
                addColorTriangle(builder, poseStack, z, x0, ym, x1, ym, x1, y1, r, g, b);
                addColorTriangle(builder, poseStack, z, x0, ym, x1, y1, x0, y1, r, g, b);
            }
            case HALF_LEFT -> {
                float xm = (x0 + x1) * 0.5f;
                addColorTriangle(builder, poseStack, z, x0, y0, xm, y0, xm, y1, r, g, b);
                addColorTriangle(builder, poseStack, z, x0, y0, xm, y1, x0, y1, r, g, b);
            }
            case HALF_RIGHT -> {
                float xm = (x0 + x1) * 0.5f;
                addColorTriangle(builder, poseStack, z, xm, y0, x1, y0, x1, y1, r, g, b);
                addColorTriangle(builder, poseStack, z, xm, y0, x1, y1, xm, y1, r, g, b);
            }
            case TRIANGLE_SW -> addColorTriangle(builder, poseStack, z, x0, y0, x1, y0, x0, y1, r, g, b);
            case TRIANGLE_SE -> addColorTriangle(builder, poseStack, z, x1, y0, x1, y1, x0, y0, r, g, b);
            case TRIANGLE_NW -> addColorTriangle(builder, poseStack, z, x0, y1, x0, y0, x1, y1, r, g, b);
            case TRIANGLE_NE -> addColorTriangle(builder, poseStack, z, x1, y1, x0, y1, x1, y0, r, g, b);
        }
    }

    private static void addColorQuad(BufferBuilder builder, PoseStack poseStack, float z,
                                     float x0, float y0, float x1, float y1,
                                     float r, float g, float b) {
        addColorTriangle(builder, poseStack, z, x0, y0, x1, y0, x1, y1, r, g, b);
        addColorTriangle(builder, poseStack, z, x0, y0, x1, y1, x0, y1, r, g, b);
    }

    private static void addColorTriangle(BufferBuilder builder, PoseStack poseStack, float z,
                                       float x0, float y0, float x1, float y1, float x2, float y2,
                                       float r, float g, float b) {
        builder.vertex(poseStack.last().pose(), x0, y0, z).color(r, g, b, 1f).endVertex();
        builder.vertex(poseStack.last().pose(), x1, y1, z).color(r, g, b, 1f).endVertex();
        builder.vertex(poseStack.last().pose(), x2, y2, z).color(r, g, b, 1f).endVertex();
    }
}
