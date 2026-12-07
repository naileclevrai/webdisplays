package net.montoyo.wd.client.renderers;

import com.cinemamod.mcef.MCEFBrowser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.montoyo.wd.client.link.LinkedScreenGroup;
import net.montoyo.wd.entity.ScreenBlockEntity;
import net.montoyo.wd.entity.ScreenData;
import net.montoyo.wd.utilities.link.CylinderScreenHelper;
import net.montoyo.wd.utilities.math.Vector2i;

/**
 * Rendu cylindrique 360° MCEF : wrap (image déroulée) ou tile (même image ×4).
 */
public final class CylinderScreenRenderer {
    private static final float SURFACE_EPS = 0.02f;
    private static final int PATTERN_SUB_U = 4;
    private static final int PATTERN_SUB_V = 4;

    private CylinderScreenRenderer() {
    }

    public static void renderGroup(ScreenBlockEntity originTe, ScreenData originScr, LinkedScreenGroup group,
                                   PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                                   boolean showTestPattern) {
        CylinderScreenHelper.CylinderParams cyl = group.getCylinderParams();
        if (cyl == null || cyl.height < 1)
            return;

        BlockPos originPos = originTe.getBlockPos();
        double ox = originPos.getX();
        double oy = originPos.getY();
        double oz = originPos.getZ();

        int segs = cyl.totalSegments();
        int segsQ = Math.max(1, cyl.segmentsPerQuarter);
        // Hauteur = étendue Y réelle des barres (détectée via shapeOrigin, pas tePos)
        int ySteps = Math.max(1, cyl.height);
        float invV = 1.0f / ySteps;
        boolean tile = group.isTileUv();
        float outerR = (float) cyl.radius + SURFACE_EPS;

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.getBuilder();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();

        if (showTestPattern) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            appendCylinderPattern(builder, poseStack, cyl, ox, oy, oz, outerR, segs, segsQ, ySteps,
                    group.getSize(), tile);
            tesselator.end();
        } else if (originScr.browser instanceof MCEFBrowser browser) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem._setShaderTexture(0, browser.getRenderer().getTextureID());
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            appendCylinderMesh(builder, poseStack, cyl, ox, oy, oz, outerR, segs, segsQ, ySteps, invV, tile);
            tesselator.end();
        }

        RenderSystem.disableDepthTest();
    }

    private static void appendCylinderMesh(BufferBuilder builder, PoseStack poseStack,
                                           CylinderScreenHelper.CylinderParams cyl,
                                           double ox, double oy, double oz, float outerR,
                                           int segs, int segsQ, int ySteps, float invV, boolean tile) {
        for (int si = 0; si < segs; si++) {
            double a0 = Math.PI * 2.0 * si / segs;
            double a1 = Math.PI * 2.0 * (si + 1) / segs;

            float u0, u1;
            if (tile) {
                // Chaque quadrant remappe 0→1 (même image ×4)
                int local = si % segsQ;
                u0 = net.montoyo.wd.utilities.BrowserTextureUv.mapU(local / (float) segsQ);
                u1 = net.montoyo.wd.utilities.BrowserTextureUv.mapU((local + 1) / (float) segsQ);
            } else {
                u0 = net.montoyo.wd.utilities.BrowserTextureUv.mapU(si / (float) segs);
                u1 = net.montoyo.wd.utilities.BrowserTextureUv.mapU((si + 1) / (float) segs);
            }

            for (int yi = 0; yi < ySteps; yi++) {
                float vBottom = 1.0f - yi * invV;
                float vTop = 1.0f - (yi + 1) * invV;
                float yb = (float) (cyl.minY + yi - oy);
                float yt = (float) (cyl.minY + yi + 1 - oy);

                float x0 = worldX(cyl, outerR, a0, ox);
                float z0 = worldZ(cyl, outerR, a0, oz);
                float x1 = worldX(cyl, outerR, a1, ox);
                float z1 = worldZ(cyl, outerR, a1, oz);

                addTexTri(builder, poseStack,
                        x0, yb, z0, u0, vBottom,
                        x0, yt, z0, u0, vTop,
                        x1, yt, z1, u1, vTop);
                addTexTri(builder, poseStack,
                        x0, yb, z0, u0, vBottom,
                        x1, yt, z1, u1, vTop,
                        x1, yb, z1, u1, vBottom);
            }
        }
    }

    private static void appendCylinderPattern(BufferBuilder builder, PoseStack poseStack,
                                              CylinderScreenHelper.CylinderParams cyl,
                                              double ox, double oy, double oz, float outerR,
                                              int segs, int segsQ, int ySteps, Vector2i groupSize, boolean tile) {
        long time = System.currentTimeMillis();
        float scanY = (time % 4000L) / 4000f;
        int canvasH = groupSize != null && groupSize.y > 0 ? groupSize.y : ySteps;

        for (int si = 0; si < segs; si++) {
            double a0 = Math.PI * 2.0 * si / segs;
            double a1 = Math.PI * 2.0 * (si + 1) / segs;

            for (int yi = 0; yi < ySteps; yi++) {
                float yb = (float) (cyl.minY + yi - oy);
                float yt = (float) (cyl.minY + yi + 1 - oy);

                for (int su = 0; su < PATTERN_SUB_U; su++) {
                    double ta0 = a0 + (a1 - a0) * su / PATTERN_SUB_U;
                    double ta1 = a0 + (a1 - a0) * (su + 1) / PATTERN_SUB_U;
                    float x0 = worldX(cyl, outerR, ta0, ox);
                    float z0 = worldZ(cyl, outerR, ta0, oz);
                    float x1 = worldX(cyl, outerR, ta1, ox);
                    float z1 = worldZ(cyl, outerR, ta1, oz);

                    for (int sv = 0; sv < PATTERN_SUB_V; sv++) {
                        float fy0 = (float) sv / PATTERN_SUB_V;
                        float fy1 = (float) (sv + 1) / PATTERN_SUB_V;
                        float ly0 = yb + (yt - yb) * fy0;
                        float ly1 = yb + (yt - yb) * fy1;

                        float nx;
                        if (tile) {
                            float local = (si % segsQ) + (su + 0.5f) / PATTERN_SUB_U;
                            nx = local / segsQ;
                        } else {
                            int canvasW = groupSize != null && groupSize.x > 0 ? groupSize.x : segs;
                            nx = (si + (su + 0.5f) / PATTERN_SUB_U) / canvasW;
                        }
                        float ny = (yi + (sv + 0.5f) / PATTERN_SUB_V) / canvasH;

                        float[] rgb = ScreenTestPatternRenderer.samplePattern(nx, ny, scanY);
                        addColorTri(builder, poseStack, x0, ly0, z0, x0, ly1, z0, x1, ly1, z1,
                                rgb[0], rgb[1], rgb[2]);
                        addColorTri(builder, poseStack, x0, ly0, z0, x1, ly1, z1, x1, ly0, z1,
                                rgb[0], rgb[1], rgb[2]);
                    }
                }
            }
        }
    }

    private static float worldX(CylinderScreenHelper.CylinderParams cyl, float r, double angle, double ox) {
        return (float) (cyl.centerX + r * Math.sin(angle) - ox);
    }

    private static float worldZ(CylinderScreenHelper.CylinderParams cyl, float r, double angle, double oz) {
        return (float) (cyl.centerZ - r * Math.cos(angle) - oz);
    }

    private static void addTexTri(BufferBuilder builder, PoseStack poseStack,
                                    float x0, float y0, float z0, float u0, float v0,
                                    float x1, float y1, float z1, float u1, float v1,
                                    float x2, float y2, float z2, float u2, float v2) {
        builder.vertex(poseStack.last().pose(), x0, y0, z0).uv(u0, v0).color(1f, 1f, 1f, 1f).endVertex();
        builder.vertex(poseStack.last().pose(), x1, y1, z1).uv(u1, v1).color(1f, 1f, 1f, 1f).endVertex();
        builder.vertex(poseStack.last().pose(), x2, y2, z2).uv(u2, v2).color(1f, 1f, 1f, 1f).endVertex();
    }

    private static void addColorTri(BufferBuilder builder, PoseStack poseStack,
                                    float x0, float y0, float z0,
                                    float x1, float y1, float z1,
                                    float x2, float y2, float z2,
                                    float r, float g, float b) {
        builder.vertex(poseStack.last().pose(), x0, y0, z0).color(r, g, b, 1f).endVertex();
        builder.vertex(poseStack.last().pose(), x1, y1, z1).color(r, g, b, 1f).endVertex();
        builder.vertex(poseStack.last().pose(), x2, y2, z2).color(r, g, b, 1f).endVertex();
    }
}
