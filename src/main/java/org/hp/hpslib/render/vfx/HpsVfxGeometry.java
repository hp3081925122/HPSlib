package org.hp.hpslib.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

// 跨版本 3D 世界特效纯几何绘制工具（1.20.1 Forge）：
// 仅输出顶点，不绑定任何具体模组贴图或图集坐标。
// textured* 系列输出 NEW_ENTITY 全亮顶点，配合 HpsVfxRenderTypes.additiveGlow / legacyEyes / translucentEmissive 使用；
// solid* 系列输出 POSITION_COLOR 纯色顶点，配合 HpsVfxRenderTypes.solidAdditiveGlow / solidTranslucent 使用。
public final class HpsVfxGeometry {
    public static final int FULL_BRIGHT = 0x00F000F0;

    private static final Vec3 AXIS_X = new Vec3(1.0, 0.0, 0.0);
    private static final Vec3 AXIS_Y = new Vec3(0.0, 1.0, 0.0);
    private static final Vec3 AXIS_Z = new Vec3(0.0, 0.0, 1.0);

    private HpsVfxGeometry() {
    }

    // ==================== 颜色打包与插值工具 ====================

    // 将 0xRRGGBB 与 0..1 透明度打包为 0xAARRGGBB。
    public static int argb(int rgb, float alpha) {
        int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    // 将浮点 RGBA（0..1）打包为 0xAARRGGBB。
    public static int argb(float red, float green, float blue, float alpha) {
        int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        int r = Mth.clamp(Math.round(red * 255.0F), 0, 255);
        int g = Mth.clamp(Math.round(green * 255.0F), 0, 255);
        int b = Mth.clamp(Math.round(blue * 255.0F), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // 按透明度预乘 RGB 通道，适用于 ONE/ONE 加法模式（如 legacyEyes）下控制亮度渐隐。
    public static int premultiplyArgb(int rgb, float alpha) {
        float k = Mth.clamp(alpha, 0.0F, 1.0F);
        int a = Math.round(k * 255.0F);
        int r = Math.round(((rgb >>> 16) & 0xFF) * k);
        int g = Math.round(((rgb >>> 8) & 0xFF) * k);
        int b = Math.round((rgb & 0xFF) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // 两个 0xRRGGBB 颜色线性插值，返回 0xRRGGBB。
    public static int mixRgb(int rgbA, int rgbB, float t) {
        float k = Mth.clamp(t, 0.0F, 1.0F);
        int r = Math.round(Mth.lerp(k, (rgbA >>> 16) & 0xFF, (rgbB >>> 16) & 0xFF));
        int g = Math.round(Mth.lerp(k, (rgbA >>> 8) & 0xFF, (rgbB >>> 8) & 0xFF));
        int b = Math.round(Mth.lerp(k, rgbA & 0xFF, rgbB & 0xFF));
        return (r << 16) | (g << 8) | b;
    }

    // ==================== 带贴图全亮原语（NEW_ENTITY 格式） ====================

    // 输出单个全亮带贴图顶点（含无受击覆盖层与全亮光照）。
    public static void texturedVertex(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            double x,
            double y,
            double z,
            float u,
            float v,
            int argb
    ) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        consumer.vertex(pose.pose(), (float) x, (float) y, (float) z)
                .color(r, g, b, a)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(FULL_BRIGHT)
                .normal(pose.normal(), 0.0F, 1.0F, 0.0F)
                .endVertex();
    }

    // 输出带贴图四边形：a-b 为 v0 边，d-c 为 v1 边；doubleSided 为真时补绘背面（供开启剔除的管线使用）。
    public static void texturedQuad(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 a,
            Vec3 b,
            Vec3 c,
            Vec3 d,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb,
            boolean doubleSided
    ) {
        if (argb == 0) {
            return;
        }
        texturedVertex(consumer, pose, a.x, a.y, a.z, u0, v0, argb);
        texturedVertex(consumer, pose, b.x, b.y, b.z, u1, v0, argb);
        texturedVertex(consumer, pose, c.x, c.y, c.z, u1, v1, argb);
        texturedVertex(consumer, pose, d.x, d.y, d.z, u0, v1, argb);
        if (doubleSided) {
            texturedVertex(consumer, pose, d.x, d.y, d.z, u0, v1, argb);
            texturedVertex(consumer, pose, c.x, c.y, c.z, u1, v1, argb);
            texturedVertex(consumer, pose, b.x, b.y, b.z, u1, v0, argb);
            texturedVertex(consumer, pose, a.x, a.y, a.z, u0, v0, argb);
        }
    }

    // 输出上下边独立颜色/透明度的带贴图渐变四边形：a-b 使用 topArgb，d-c 使用 bottomArgb。
    public static void texturedGradientQuad(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 a,
            Vec3 b,
            Vec3 c,
            Vec3 d,
            float u0,
            float v0,
            float u1,
            float v1,
            int topArgb,
            int bottomArgb,
            boolean doubleSided
    ) {
        if (topArgb == 0 && bottomArgb == 0) {
            return;
        }
        texturedVertex(consumer, pose, a.x, a.y, a.z, u0, v0, topArgb);
        texturedVertex(consumer, pose, b.x, b.y, b.z, u1, v0, topArgb);
        texturedVertex(consumer, pose, c.x, c.y, c.z, u1, v1, bottomArgb);
        texturedVertex(consumer, pose, d.x, d.y, d.z, u0, v1, bottomArgb);
        if (doubleSided) {
            texturedVertex(consumer, pose, d.x, d.y, d.z, u0, v1, bottomArgb);
            texturedVertex(consumer, pose, c.x, c.y, c.z, u1, v1, bottomArgb);
            texturedVertex(consumer, pose, b.x, b.y, b.z, u1, v0, topArgb);
            texturedVertex(consumer, pose, a.x, a.y, a.z, u0, v0, topArgb);
        }
    }

    // 贴地水平方片（使用整张贴图 0..1 UV）。
    public static void texturedGroundQuad(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double radius,
            int argb
    ) {
        texturedGroundQuad(consumer, pose, center, radius, 0.0F, 0.0F, 1.0F, 1.0F, argb);
    }

    // 贴地水平方片（支持自定义图集 UV 区域）。
    public static void texturedGroundQuad(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double radius,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb
    ) {
        if (radius <= 1.0E-6 || argb == 0) {
            return;
        }
        Vec3 a = center.add(-radius, 0.0, -radius);
        Vec3 b = center.add(radius, 0.0, -radius);
        Vec3 c = center.add(radius, 0.0, radius);
        Vec3 d = center.add(-radius, 0.0, radius);
        texturedQuad(consumer, pose, a, b, c, d, u0, v0, u1, v1, argb, false);
    }

    // 贴地带贴图圆环（支持内缘抬升 innerLift 形成锥形冲击波，v0 位于外缘、v1 位于内缘）。
    public static void texturedRing(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double innerRadius,
            double outerRadius,
            double innerLift,
            int segments,
            float u0,
            float v0,
            float u1,
            float v1,
            int innerArgb,
            int outerArgb
    ) {
        double inner = Math.max(0.0, innerRadius);
        if (segments < 3 || outerRadius <= inner + 1.0E-6 || (innerArgb == 0 && outerArgb == 0)) {
            return;
        }
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            double c0 = Math.cos(a0);
            double s0 = Math.sin(a0);
            double c1 = Math.cos(a1);
            double s1 = Math.sin(a1);
            Vec3 o0 = center.add(c0 * outerRadius, 0.0, s0 * outerRadius);
            Vec3 o1 = center.add(c1 * outerRadius, 0.0, s1 * outerRadius);
            Vec3 i1 = center.add(c1 * inner, innerLift, s1 * inner);
            Vec3 i0 = center.add(c0 * inner, innerLift, s0 * inner);
            texturedGradientQuad(consumer, pose, o0, o1, i1, i0, u0, v0, u1, v1, outerArgb, innerArgb, false);
        }
    }

    // 竖直圆柱/锥台带贴图光墙（适合扩散火墙、冲天光柱、护盾罩，uRepeat 为沿圆周平铺次数，vTop/vBottom 可随时间滚动）。
    public static void texturedCylinderWall(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double bottomRadius,
            double topRadius,
            double height,
            int segments,
            float uRepeat,
            float vTop,
            float vBottom,
            int bottomArgb,
            int topArgb
    ) {
        if (segments < 3 || Math.abs(height) <= 1.0E-6 || (bottomRadius <= 1.0E-6 && topRadius <= 1.0E-6) || (bottomArgb == 0 && topArgb == 0)) {
            return;
        }
        double step = Math.PI * 2.0 / segments;
        float uStep = uRepeat / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            double c0 = Math.cos(a0);
            double s0 = Math.sin(a0);
            double c1 = Math.cos(a1);
            double s1 = Math.sin(a1);
            Vec3 t0 = center.add(c0 * topRadius, height, s0 * topRadius);
            Vec3 t1 = center.add(c1 * topRadius, height, s1 * topRadius);
            Vec3 b1 = center.add(c1 * bottomRadius, 0.0, s1 * bottomRadius);
            Vec3 b0 = center.add(c0 * bottomRadius, 0.0, s0 * bottomRadius);
            float u0 = i * uStep;
            float u1 = (i + 1) * uStep;
            texturedGradientQuad(consumer, pose, t0, t1, b1, b0, u0, vTop, u1, vBottom, topArgb, bottomArgb, false);
        }
    }

    // 任意方向带贴图 3D 圆柱/圆锥光束（两端粗细与颜色可独立配置，vStart/vEnd 支持沿光束滚动）。
    public static void texturedBeamTube(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 from,
            Vec3 to,
            double startRadius,
            double endRadius,
            int segments,
            float uRepeat,
            float vStart,
            float vEnd,
            int startArgb,
            int endArgb
    ) {
        Vec3 along = to.subtract(from);
        if (segments < 3 || along.lengthSqr() < 1.0E-8 || (startRadius <= 1.0E-6 && endRadius <= 1.0E-6) || (startArgb == 0 && endArgb == 0)) {
            return;
        }
        Vec3 axis = along.normalize();
        Vec3 right = perpendicularUnit(axis);
        Vec3 up = right.cross(axis).normalize();
        double step = Math.PI * 2.0 / segments;
        float uStep = uRepeat / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            Vec3 dir0 = right.scale(Math.cos(a0)).add(up.scale(Math.sin(a0)));
            Vec3 dir1 = right.scale(Math.cos(a1)).add(up.scale(Math.sin(a1)));
            Vec3 s0 = from.add(dir0.scale(startRadius));
            Vec3 s1 = from.add(dir1.scale(startRadius));
            Vec3 e1 = to.add(dir1.scale(endRadius));
            Vec3 e0 = to.add(dir0.scale(endRadius));
            float u0 = i * uStep;
            float u1 = (i + 1) * uStep;
            texturedGradientQuad(consumer, pose, s0, s1, e1, e0, u0, vStart, u1, vEnd, startArgb, endArgb, false);
        }
    }

    // 任意方向带贴图十字交叉光带（两片互相垂直的面片，斜视角下同样饱满可见）。
    public static void texturedCrossRibbon(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 from,
            Vec3 to,
            double halfWidth,
            float u0,
            float v0,
            float u1,
            float v1,
            int startArgb,
            int endArgb
    ) {
        Vec3 along = to.subtract(from);
        if (halfWidth <= 1.0E-6 || along.lengthSqr() < 1.0E-8 || (startArgb == 0 && endArgb == 0)) {
            return;
        }
        Vec3 axis = along.normalize();
        Vec3 first = perpendicularUnit(axis).scale(halfWidth);
        Vec3 second = axis.cross(first).normalize().scale(halfWidth);
        texturedGradientQuad(consumer, pose, from.subtract(first), from.add(first), to.add(first), to.subtract(first), u0, v0, u1, v1, startArgb, endArgb, false);
        texturedGradientQuad(consumer, pose, from.subtract(second), from.add(second), to.add(second), to.subtract(second), u0, v0, u1, v1, startArgb, endArgb, false);
    }

    // 面向相机的公告板方片（使用整张贴图，cameraOrientation 可直接传入 camera.rotation()）。
    public static void texturedBillboard(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Quaternionfc cameraOrientation,
            Vec3 center,
            float halfSize,
            float rollRadians,
            int argb
    ) {
        texturedBillboard(consumer, pose, cameraOrientation, center, halfSize, halfSize, rollRadians, 0.0F, 0.0F, 1.0F, 1.0F, argb, false);
    }

    // 面向相机的公告板矩形面片（支持非等比宽高、自转角与自定义图集 UV）。
    public static void texturedBillboard(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Quaternionfc cameraOrientation,
            Vec3 center,
            float halfWidth,
            float halfHeight,
            float rollRadians,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb,
            boolean doubleSided
    ) {
        if (halfWidth <= 1.0E-6F || halfHeight <= 1.0E-6F || argb == 0) {
            return;
        }
        Quaternionf rot = new Quaternionf(cameraOrientation);
        if (rollRadians != 0.0F) {
            rot.rotateZ(rollRadians);
        }
        Vector3f tl = new Vector3f(halfWidth, halfHeight, 0.0F).rotate(rot);
        Vector3f bl = new Vector3f(halfWidth, -halfHeight, 0.0F).rotate(rot);
        Vector3f br = new Vector3f(-halfWidth, -halfHeight, 0.0F).rotate(rot);
        Vector3f tr = new Vector3f(-halfWidth, halfHeight, 0.0F).rotate(rot);

        Vec3 pTl = center.add(tl.x(), tl.y(), tl.z());
        Vec3 pBl = center.add(bl.x(), bl.y(), bl.z());
        Vec3 pBr = center.add(br.x(), br.y(), br.z());
        Vec3 pTr = center.add(tr.x(), tr.y(), tr.z());

        texturedVertex(consumer, pose, pTl.x, pTl.y, pTl.z, u0, v0, argb);
        texturedVertex(consumer, pose, pBl.x, pBl.y, pBl.z, u0, v1, argb);
        texturedVertex(consumer, pose, pBr.x, pBr.y, pBr.z, u1, v1, argb);
        texturedVertex(consumer, pose, pTr.x, pTr.y, pTr.z, u1, v0, argb);
        if (doubleSided) {
            texturedVertex(consumer, pose, pTr.x, pTr.y, pTr.z, u1, v0, argb);
            texturedVertex(consumer, pose, pBr.x, pBr.y, pBr.z, u1, v1, argb);
            texturedVertex(consumer, pose, pBl.x, pBl.y, pBl.z, u0, v1, argb);
            texturedVertex(consumer, pose, pTl.x, pTl.y, pTl.z, u0, v0, argb);
        }
    }

    // ==================== 无贴图纯色原语（POSITION_COLOR 格式） ====================

    // 输出单个无贴图纯色顶点。
    public static void solidVertex(VertexConsumer consumer, Matrix4f matrix, double x, double y, double z, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        consumer.vertex(matrix, (float) x, (float) y, (float) z)
                .color(r, g, b, a)
                .endVertex();
    }

    // 输出无贴图纯色四边形。
    public static void solidQuad(VertexConsumer consumer, Matrix4f matrix, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
        if ((argb >>> 24) == 0) {
            return;
        }
        solidVertex(consumer, matrix, a.x, a.y, a.z, argb);
        solidVertex(consumer, matrix, b.x, b.y, b.z, argb);
        solidVertex(consumer, matrix, c.x, c.y, c.z, argb);
        solidVertex(consumer, matrix, d.x, d.y, d.z, argb);
    }

    // 输出上下边独立颜色的无贴图纯色渐变四边形：a-b 使用 topArgb，d-c 使用 bottomArgb。
    public static void solidGradientQuad(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 a,
            Vec3 b,
            Vec3 c,
            Vec3 d,
            int topArgb,
            int bottomArgb
    ) {
        if ((topArgb >>> 24) == 0 && (bottomArgb >>> 24) == 0) {
            return;
        }
        solidVertex(consumer, matrix, a.x, a.y, a.z, topArgb);
        solidVertex(consumer, matrix, b.x, b.y, b.z, topArgb);
        solidVertex(consumer, matrix, c.x, c.y, c.z, bottomArgb);
        solidVertex(consumer, matrix, d.x, d.y, d.z, bottomArgb);
    }

    // 水平纯色渐变圆环（内缘 innerArgb、外缘 outerArgb）。
    public static void solidFlatRing(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double innerRadius,
            double outerRadius,
            int segments,
            double phaseRadians,
            int innerArgb,
            int outerArgb
    ) {
        double inner = Math.max(0.0, innerRadius);
        if (segments < 3 || outerRadius <= inner + 1.0E-6 || ((innerArgb >>> 24) == 0 && (outerArgb >>> 24) == 0)) {
            return;
        }
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step + phaseRadians;
            double a1 = (i + 1) * step + phaseRadians;
            Vec3 d0 = AXIS_X.scale(Math.cos(a0)).add(AXIS_Z.scale(Math.sin(a0)));
            Vec3 d1 = AXIS_X.scale(Math.cos(a1)).add(AXIS_Z.scale(Math.sin(a1)));
            solidGradientQuad(
                    consumer,
                    matrix,
                    center.add(d0.scale(outerRadius)),
                    center.add(d1.scale(outerRadius)),
                    center.add(d1.scale(inner)),
                    center.add(d0.scale(inner)),
                    outerArgb,
                    innerArgb
            );
        }
    }

    // 水平断续旋转阵纹环（dashDutyRatio 为每段实线占比，范围 0..1，常见取 0.6F）。
    public static void solidDashedRing(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double innerRadius,
            double outerRadius,
            int dashes,
            float dashDutyRatio,
            double phaseRadians,
            int argb
    ) {
        double inner = Math.max(0.0, innerRadius);
        float duty = Mth.clamp(dashDutyRatio, 0.01F, 1.0F);
        if (dashes < 1 || outerRadius <= inner + 1.0E-6 || (argb >>> 24) == 0) {
            return;
        }
        double step = Math.PI * 2.0 / dashes;
        for (int i = 0; i < dashes; i++) {
            double a0 = i * step + phaseRadians;
            double a1 = a0 + step * duty;
            Vec3 d0 = AXIS_X.scale(Math.cos(a0)).add(AXIS_Z.scale(Math.sin(a0)));
            Vec3 d1 = AXIS_X.scale(Math.cos(a1)).add(AXIS_Z.scale(Math.sin(a1)));
            solidQuad(
                    consumer,
                    matrix,
                    center.add(d0.scale(inner)),
                    center.add(d0.scale(outerRadius)),
                    center.add(d1.scale(outerRadius)),
                    center.add(d1.scale(inner)),
                    argb
            );
        }
    }

    // 贴地纯色渐变光盘（中心 centerArgb、边缘 edgeArgb，常用于落点光斑与范围预警）。
    public static void solidDisc(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double radius,
            int segments,
            int centerArgb,
            int edgeArgb
    ) {
        if (segments < 3 || radius <= 1.0E-6 || ((centerArgb >>> 24) == 0 && (edgeArgb >>> 24) == 0)) {
            return;
        }
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            Vec3 e0 = center.add(Math.cos(a0) * radius, 0.0, Math.sin(a0) * radius);
            Vec3 e1 = center.add(Math.cos(a1) * radius, 0.0, Math.sin(a1) * radius);
            solidVertex(consumer, matrix, center.x, center.y, center.z, centerArgb);
            solidVertex(consumer, matrix, e0.x, e0.y, e0.z, edgeArgb);
            solidVertex(consumer, matrix, e1.x, e1.y, e1.z, edgeArgb);
            solidVertex(consumer, matrix, center.x, center.y, center.z, centerArgb);
        }
    }

    // 竖直纯色光墙/锥台光柱（底边 bottomArgb、顶边 topArgb）。
    public static void solidCylinderWall(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double bottomRadius,
            double topRadius,
            double height,
            int segments,
            int bottomArgb,
            int topArgb
    ) {
        if (segments < 3 || Math.abs(height) <= 1.0E-6 || (bottomRadius <= 1.0E-6 && topRadius <= 1.0E-6) || ((bottomArgb >>> 24) == 0 && (topArgb >>> 24) == 0)) {
            return;
        }
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            double c0 = Math.cos(a0);
            double s0 = Math.sin(a0);
            double c1 = Math.cos(a1);
            double s1 = Math.sin(a1);
            solidGradientQuad(
                    consumer,
                    matrix,
                    center.add(c0 * topRadius, height, s0 * topRadius),
                    center.add(c1 * topRadius, height, s1 * topRadius),
                    center.add(c1 * bottomRadius, 0.0, s1 * bottomRadius),
                    center.add(c0 * bottomRadius, 0.0, s0 * bottomRadius),
                    topArgb,
                    bottomArgb
            );
        }
    }

    // 任意方向纯色 3D 圆管/光束核心（两端粗细与颜色可独立配置）。
    public static void solidBeamTube(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 from,
            Vec3 to,
            double startRadius,
            double endRadius,
            int segments,
            int startArgb,
            int endArgb
    ) {
        Vec3 along = to.subtract(from);
        if (segments < 3 || along.lengthSqr() < 1.0E-8 || (startRadius <= 1.0E-6 && endRadius <= 1.0E-6) || ((startArgb >>> 24) == 0 && (endArgb >>> 24) == 0)) {
            return;
        }
        Vec3 axis = along.normalize();
        Vec3 right = perpendicularUnit(axis);
        Vec3 up = right.cross(axis).normalize();
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            Vec3 dir0 = right.scale(Math.cos(a0)).add(up.scale(Math.sin(a0)));
            Vec3 dir1 = right.scale(Math.cos(a1)).add(up.scale(Math.sin(a1)));
            solidGradientQuad(
                    consumer,
                    matrix,
                    from.add(dir0.scale(startRadius)),
                    from.add(dir1.scale(startRadius)),
                    to.add(dir1.scale(endRadius)),
                    to.add(dir0.scale(endRadius)),
                    startArgb,
                    endArgb
            );
        }
    }

    // 任意方向纯色十字交叉光带（两片互相垂直的面片）。
    public static void solidCrossRibbon(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 from,
            Vec3 to,
            double halfWidth,
            int startArgb,
            int endArgb
    ) {
        Vec3 along = to.subtract(from);
        if (halfWidth <= 1.0E-6 || along.lengthSqr() < 1.0E-8 || ((startArgb >>> 24) == 0 && (endArgb >>> 24) == 0)) {
            return;
        }
        Vec3 axis = along.normalize();
        Vec3 first = perpendicularUnit(axis).scale(halfWidth);
        Vec3 second = axis.cross(first).normalize().scale(halfWidth);
        solidGradientQuad(consumer, matrix, from.subtract(first), from.add(first), to.add(first), to.subtract(first), startArgb, endArgb);
        solidGradientQuad(consumer, matrix, from.subtract(second), from.add(second), to.add(second), to.subtract(second), startArgb, endArgb);
    }

    // 垂直于指定方向轴的纯色圆环（常用于炮口蓄力光圈、光束外缠绕环）。
    public static void solidAxisRing(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            Vec3 axis,
            double innerRadius,
            double outerRadius,
            int segments,
            double phaseRadians,
            int innerArgb,
            int outerArgb
    ) {
        double inner = Math.max(0.0, innerRadius);
        if (segments < 3 || outerRadius <= inner + 1.0E-6 || axis.lengthSqr() < 1.0E-8 || ((innerArgb >>> 24) == 0 && (outerArgb >>> 24) == 0)) {
            return;
        }
        Vec3 normal = axis.normalize();
        Vec3 right = perpendicularUnit(normal);
        Vec3 up = right.cross(normal).normalize();
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step + phaseRadians;
            double a1 = (i + 1) * step + phaseRadians;
            Vec3 d0 = right.scale(Math.cos(a0)).add(up.scale(Math.sin(a0)));
            Vec3 d1 = right.scale(Math.cos(a1)).add(up.scale(Math.sin(a1)));
            solidGradientQuad(
                    consumer,
                    matrix,
                    center.add(d0.scale(outerRadius)),
                    center.add(d1.scale(outerRadius)),
                    center.add(d1.scale(inner)),
                    center.add(d0.scale(inner)),
                    outerArgb,
                    innerArgb
            );
        }
    }

    // 无贴图纯色球壳（经纬四边形网格，适合能量护盾、蓄力球体、爆炸光球）。
    public static void solidSphereShell(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double radius,
            int rings,
            int segments,
            int argb
    ) {
        if (rings < 2 || segments < 3 || radius <= 1.0E-6 || (argb >>> 24) == 0) {
            return;
        }
        double latStep = Math.PI / rings;
        double lonStep = Math.PI * 2.0 / segments;
        for (int lat = 0; lat < rings; lat++) {
            double phi0 = -Math.PI * 0.5 + lat * latStep;
            double phi1 = -Math.PI * 0.5 + (lat + 1) * latStep;
            double y0 = Math.sin(phi0) * radius;
            double y1 = Math.sin(phi1) * radius;
            double r0 = Math.cos(phi0) * radius;
            double r1 = Math.cos(phi1) * radius;
            for (int lon = 0; lon < segments; lon++) {
                double t0 = lon * lonStep;
                double t1 = (lon + 1) * lonStep;
                double c0 = Math.cos(t0);
                double s0 = Math.sin(t0);
                double c1 = Math.cos(t1);
                double s1 = Math.sin(t1);
                Vec3 p00 = center.add(c0 * r0, y0, s0 * r0);
                Vec3 p01 = center.add(c1 * r0, y0, s1 * r0);
                Vec3 p11 = center.add(c1 * r1, y1, s1 * r1);
                Vec3 p10 = center.add(c0 * r1, y1, s0 * r1);
                solidQuad(consumer, matrix, p00, p10, p11, p01, argb);
            }
        }
    }

    // 为任意单位方向轴构造稳定的正交参考单位向量，避免接近竖直轴时发生奇异。
    private static Vec3 perpendicularUnit(Vec3 unitAxis) {
        Vec3 reference = Math.abs(unitAxis.y) > 0.95 ? AXIS_X : AXIS_Y;
        return unitAxis.cross(reference).normalize();
    }
}
