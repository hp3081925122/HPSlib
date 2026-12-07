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

import java.util.Random;
import java.util.function.DoubleBinaryOperator;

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

    // ==================== 缓动曲线与正交基工具 ====================

    // 三次缓出曲线（快速起手、柔和收尾，常用于冲击波扩散与光圈扩张）。
    public static float easeOutCubic(float t) {
        float k = 1.0F - Mth.clamp(t, 0.0F, 1.0F);
        return 1.0F - k * k * k;
    }

    // 三次缓入曲线（蓄力加速，常用于下落预警与聚能收缩）。
    public static float easeInCubic(float t) {
        float k = Mth.clamp(t, 0.0F, 1.0F);
        return k * k * k;
    }

    // 平滑阶跃插值（3t^2 - 2t^3）。
    public static float smoothstep(float t) {
        float k = Mth.clamp(t, 0.0F, 1.0F);
        return k * k * (3.0F - 2.0F * k);
    }

    // 返回与指定方向轴正交的两个单位参考向量 {right, up}。
    public static Vec3[] perpendicularBasis(Vec3 axis) {
        if (axis == null || axis.lengthSqr() < 1.0E-8) {
            return new Vec3[]{AXIS_X, AXIS_Z};
        }
        Vec3 normal = axis.normalize();
        Vec3 right = perpendicularUnit(normal);
        Vec3 up = right.cross(normal).normalize();
        return new Vec3[]{right, up};
    }

    // ==================== 折线闪电生成与绘制 ====================

    // 生成从 from 到 to 的确定性折线闪电顶点序列（端点固定，中间按正弦包络施加随机抖动）。
    public static Vec3[] lightningPoints(Vec3 from, Vec3 to, int segments, double jitter, long seed) {
        int steps = Math.max(1, segments);
        Vec3[] points = new Vec3[steps + 1];
        points[0] = from;
        points[steps] = to;
        if (steps == 1) {
            return points;
        }
        Vec3 along = to.subtract(from);
        if (along.lengthSqr() < 1.0E-8) {
            for (int i = 1; i < steps; i++) {
                points[i] = from;
            }
            return points;
        }
        Vec3[] basis = perpendicularBasis(along);
        Random random = new Random(seed);
        for (int i = 1; i < steps; i++) {
            double t = i / (double) steps;
            double envelope = Math.sin(Math.PI * t);
            double ox = (random.nextDouble() * 2.0 - 1.0) * jitter * envelope;
            double oy = (random.nextDouble() * 2.0 - 1.0) * jitter * envelope;
            points[i] = from.add(along.scale(t))
                    .add(basis[0].scale(ox))
                    .add(basis[1].scale(oy));
        }
        return points;
    }

    // 绘制无贴图双层折线闪电（外层 glowArgb + 核心 coreArgb，支持随机分叉数 branches）。
    public static void solidLightningBolt(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 from,
            Vec3 to,
            int segments,
            double jitter,
            double halfWidth,
            long seed,
            int coreArgb,
            int glowArgb,
            int branches
    ) {
        if (halfWidth <= 1.0E-6 || ((coreArgb >>> 24) == 0 && (glowArgb >>> 24) == 0)) {
            return;
        }
        Vec3[] mainPoints = lightningPoints(from, to, segments, jitter, seed);
        drawSolidBoltPath(consumer, matrix, mainPoints, halfWidth, coreArgb, glowArgb);

        int branchCount = Math.max(0, Math.min(branches, Math.max(0, mainPoints.length - 2)));
        if (branchCount <= 0) {
            return;
        }
        Random random = new Random(seed ^ 0x5DEECE66DL);
        double totalLen = from.distanceTo(to);
        Vec3 mainDir = to.subtract(from);
        Vec3[] basis = perpendicularBasis(mainDir);
        for (int b = 0; b < branchCount; b++) {
            int startIdx = 1 + random.nextInt(mainPoints.length - 2);
            Vec3 origin = mainPoints[startIdx];
            double angle = random.nextDouble() * Math.PI * 2.0;
            Vec3 sideDir = basis[0].scale(Math.cos(angle)).add(basis[1].scale(Math.sin(angle)));
            Vec3 branchEnd = origin
                    .add(mainDir.normalize().scale(totalLen * (0.22 + random.nextDouble() * 0.22)))
                    .add(sideDir.scale(totalLen * (0.14 + random.nextDouble() * 0.18)));
            Vec3[] branchPoints = lightningPoints(origin, branchEnd, Math.max(2, segments / 2), jitter * 0.65, seed + 131L * (b + 1));
            drawSolidBoltPath(consumer, matrix, branchPoints, halfWidth * 0.62, coreArgb, glowArgb);
        }
    }

    // 绘制带贴图折线闪电（沿折线逐段输出十字交叉光带）。
    public static void texturedLightningBolt(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 from,
            Vec3 to,
            int segments,
            double jitter,
            double halfWidth,
            long seed,
            float u0,
            float v0,
            float u1,
            float v1,
            int startArgb,
            int endArgb
    ) {
        if (halfWidth <= 1.0E-6 || (startArgb == 0 && endArgb == 0)) {
            return;
        }
        Vec3[] points = lightningPoints(from, to, segments, jitter, seed);
        for (int i = 0; i < points.length - 1; i++) {
            texturedCrossRibbon(consumer, pose, points[i], points[i + 1], halfWidth, u0, v0, u1, v1, startArgb, endArgb);
        }
    }

    private static void drawSolidBoltPath(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3[] points,
            double halfWidth,
            int coreArgb,
            int glowArgb
    ) {
        for (int i = 0; i < points.length - 1; i++) {
            if ((glowArgb >>> 24) != 0) {
                solidCrossRibbon(consumer, matrix, points[i], points[i + 1], halfWidth * 1.9, glowArgb, glowArgb);
            }
            if ((coreArgb >>> 24) != 0) {
                solidCrossRibbon(consumer, matrix, points[i], points[i + 1], halfWidth, coreArgb, coreArgb);
            }
        }
    }

    // ==================== 多段拖尾丝带与光墙 ====================

    // 面向相机展开的无贴图多段拖尾丝带（常用于投射物尾迹、武器拖尾、能量锁链）。
    public static void solidRibbon(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3[] points,
            float[] halfWidths,
            int[] argbs,
            Vec3 cameraPos
    ) {
        if (points == null || halfWidths == null || argbs == null || points.length < 2) {
            return;
        }
        int n = Math.min(points.length, Math.min(halfWidths.length, argbs.length));
        if (n < 2) {
            return;
        }
        Vec3 prevLeft = null;
        Vec3 prevRight = null;
        int prevArgb = 0;
        for (int i = 0; i < n; i++) {
            Vec3 p = points[i];
            Vec3 tangent = ribbonTangent(points, i, n);
            Vec3 toCam = cameraPos.subtract(p);
            Vec3 side = tangent.cross(toCam);
            if (side.lengthSqr() < 1.0E-8) {
                side = perpendicularUnit(tangent);
            } else {
                side = side.normalize();
            }
            Vec3 offset = side.scale(Math.max(0.0F, halfWidths[i]));
            Vec3 left = p.add(offset);
            Vec3 right = p.subtract(offset);
            int curArgb = argbs[i];
            if (i > 0) {
                solidGradientQuad(consumer, matrix, prevLeft, prevRight, right, left, prevArgb, curArgb);
            }
            prevLeft = left;
            prevRight = right;
            prevArgb = curArgb;
        }
    }

    // 水平贴地展开的无贴图多段丝带（适合地面冲锋轨迹、裂隙路径与地毯式拖尾）。
    public static void solidFlatRibbon(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3[] points,
            float[] halfWidths,
            int[] argbs
    ) {
        if (points == null || halfWidths == null || argbs == null || points.length < 2) {
            return;
        }
        int n = Math.min(points.length, Math.min(halfWidths.length, argbs.length));
        if (n < 2) {
            return;
        }
        Vec3 prevLeft = null;
        Vec3 prevRight = null;
        int prevArgb = 0;
        for (int i = 0; i < n; i++) {
            Vec3 p = points[i];
            Vec3 tangent = ribbonTangent(points, i, n);
            Vec3 flat = new Vec3(-tangent.z, 0.0, tangent.x);
            flat = flat.lengthSqr() < 1.0E-8 ? AXIS_X : flat.normalize();
            Vec3 offset = flat.scale(Math.max(0.0F, halfWidths[i]));
            Vec3 left = p.add(offset);
            Vec3 right = p.subtract(offset);
            int curArgb = argbs[i];
            if (i > 0) {
                solidGradientQuad(consumer, matrix, prevLeft, prevRight, right, left, prevArgb, curArgb);
            }
            prevLeft = left;
            prevRight = right;
            prevArgb = curArgb;
        }
    }

    // 面向相机展开的带贴图多段拖尾丝带（uStart..uEnd 沿路径展开，v 覆盖 0..1）。
    public static void texturedRibbon(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3[] points,
            float[] halfWidths,
            int[] argbs,
            Vec3 cameraPos,
            float uStart,
            float uEnd
    ) {
        if (points == null || halfWidths == null || argbs == null || points.length < 2) {
            return;
        }
        int n = Math.min(points.length, Math.min(halfWidths.length, argbs.length));
        if (n < 2) {
            return;
        }
        Vec3 prevLeft = null;
        Vec3 prevRight = null;
        int prevArgb = 0;
        float prevU = uStart;
        for (int i = 0; i < n; i++) {
            float t = i / (float) (n - 1);
            float u = Mth.lerp(t, uStart, uEnd);
            Vec3 p = points[i];
            Vec3 tangent = ribbonTangent(points, i, n);
            Vec3 toCam = cameraPos.subtract(p);
            Vec3 side = tangent.cross(toCam);
            if (side.lengthSqr() < 1.0E-8) {
                side = perpendicularUnit(tangent);
            } else {
                side = side.normalize();
            }
            Vec3 offset = side.scale(Math.max(0.0F, halfWidths[i]));
            Vec3 left = p.add(offset);
            Vec3 right = p.subtract(offset);
            int curArgb = argbs[i];
            if (i > 0 && (prevArgb != 0 || curArgb != 0)) {
                texturedVertex(consumer, pose, prevLeft.x, prevLeft.y, prevLeft.z, prevU, 0.0F, prevArgb);
                texturedVertex(consumer, pose, left.x, left.y, left.z, u, 0.0F, curArgb);
                texturedVertex(consumer, pose, right.x, right.y, right.z, u, 1.0F, curArgb);
                texturedVertex(consumer, pose, prevRight.x, prevRight.y, prevRight.z, prevU, 1.0F, prevArgb);
            }
            prevLeft = left;
            prevRight = right;
            prevArgb = curArgb;
            prevU = u;
        }
    }

    // 水平贴地展开的带贴图多段丝带（uStart..uEnd 沿路径展开）。
    public static void texturedFlatRibbon(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3[] points,
            float[] halfWidths,
            int[] argbs,
            float uStart,
            float uEnd
    ) {
        if (points == null || halfWidths == null || argbs == null || points.length < 2) {
            return;
        }
        int n = Math.min(points.length, Math.min(halfWidths.length, argbs.length));
        if (n < 2) {
            return;
        }
        Vec3 prevLeft = null;
        Vec3 prevRight = null;
        int prevArgb = 0;
        float prevU = uStart;
        for (int i = 0; i < n; i++) {
            float t = i / (float) (n - 1);
            float u = Mth.lerp(t, uStart, uEnd);
            Vec3 p = points[i];
            Vec3 tangent = ribbonTangent(points, i, n);
            Vec3 flat = new Vec3(-tangent.z, 0.0, tangent.x);
            flat = flat.lengthSqr() < 1.0E-8 ? AXIS_X : flat.normalize();
            Vec3 offset = flat.scale(Math.max(0.0F, halfWidths[i]));
            Vec3 left = p.add(offset);
            Vec3 right = p.subtract(offset);
            int curArgb = argbs[i];
            if (i > 0 && (prevArgb != 0 || curArgb != 0)) {
                texturedVertex(consumer, pose, prevLeft.x, prevLeft.y, prevLeft.z, prevU, 0.0F, prevArgb);
                texturedVertex(consumer, pose, left.x, left.y, left.z, u, 0.0F, curArgb);
                texturedVertex(consumer, pose, right.x, right.y, right.z, u, 1.0F, curArgb);
                texturedVertex(consumer, pose, prevRight.x, prevRight.y, prevRight.z, prevU, 1.0F, prevArgb);
            }
            prevLeft = left;
            prevRight = right;
            prevArgb = curArgb;
            prevU = u;
        }
    }

    // 沿任意路径竖直立起的无贴图光墙条带（每点可独立设置高度、底部颜色与顶部颜色）。
    public static void solidWallStrip(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3[] bases,
            float[] heights,
            int[] bottomArgbs,
            int[] topArgbs
    ) {
        if (bases == null || heights == null || bottomArgbs == null || topArgbs == null) {
            return;
        }
        int n = Math.min(bases.length, Math.min(heights.length, Math.min(bottomArgbs.length, topArgbs.length)));
        if (n < 2) {
            return;
        }
        for (int i = 0; i < n - 1; i++) {
            Vec3 b0 = bases[i];
            Vec3 b1 = bases[i + 1];
            Vec3 t0 = b0.add(0.0, heights[i], 0.0);
            Vec3 t1 = b1.add(0.0, heights[i + 1], 0.0);
            if (((topArgbs[i] >>> 24) == 0 && (topArgbs[i + 1] >>> 24) == 0
                    && (bottomArgbs[i] >>> 24) == 0 && (bottomArgbs[i + 1] >>> 24) == 0)) {
                continue;
            }
            solidVertex(consumer, matrix, t0.x, t0.y, t0.z, topArgbs[i]);
            solidVertex(consumer, matrix, t1.x, t1.y, t1.z, topArgbs[i + 1]);
            solidVertex(consumer, matrix, b1.x, b1.y, b1.z, bottomArgbs[i + 1]);
            solidVertex(consumer, matrix, b0.x, b0.y, b0.z, bottomArgbs[i]);
        }
    }

    // 沿任意路径竖直立起的带贴图光墙条带（适合火焰幕墙、剑气墙与牢笼结界）。
    public static void texturedWallStrip(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3[] bases,
            float[] heights,
            int[] bottomArgbs,
            int[] topArgbs,
            float uRepeat,
            float vTop,
            float vBottom
    ) {
        if (bases == null || heights == null || bottomArgbs == null || topArgbs == null) {
            return;
        }
        int n = Math.min(bases.length, Math.min(heights.length, Math.min(bottomArgbs.length, topArgbs.length)));
        if (n < 2) {
            return;
        }
        for (int i = 0; i < n - 1; i++) {
            float u0 = uRepeat * i / (float) (n - 1);
            float u1 = uRepeat * (i + 1) / (float) (n - 1);
            Vec3 b0 = bases[i];
            Vec3 b1 = bases[i + 1];
            Vec3 t0 = b0.add(0.0, heights[i], 0.0);
            Vec3 t1 = b1.add(0.0, heights[i + 1], 0.0);
            texturedVertex(consumer, pose, t0.x, t0.y, t0.z, u0, vTop, topArgbs[i]);
            texturedVertex(consumer, pose, t1.x, t1.y, t1.z, u1, vTop, topArgbs[i + 1]);
            texturedVertex(consumer, pose, b1.x, b1.y, b1.z, u1, vBottom, bottomArgbs[i + 1]);
            texturedVertex(consumer, pose, b0.x, b0.y, b0.z, u0, vBottom, bottomArgbs[i]);
        }
    }

    // ==================== 弧形斩击、扇形与直线预警 ====================

    // 水平弧形刀光/扇形环带（支持起止弧度角与首尾渐隐系数，常用于横扫刀光与扇形边界）。
    public static void solidArcBand(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double innerRadius,
            double outerRadius,
            double startRadians,
            double sweepRadians,
            int segments,
            int innerArgb,
            int outerArgb,
            boolean fadeEnds
    ) {
        double inner = Math.max(0.0, innerRadius);
        if (segments < 1 || outerRadius <= inner + 1.0E-6 || Math.abs(sweepRadians) < 1.0E-6
                || ((innerArgb >>> 24) == 0 && (outerArgb >>> 24) == 0)) {
            return;
        }
        for (int i = 0; i < segments; i++) {
            float t0 = i / (float) segments;
            float t1 = (i + 1) / (float) segments;
            double a0 = startRadians + sweepRadians * t0;
            double a1 = startRadians + sweepRadians * t1;
            float end0 = fadeEnds ? (float) Math.sin(Math.PI * t0) : 1.0F;
            float end1 = fadeEnds ? (float) Math.sin(Math.PI * t1) : 1.0F;
            int out0 = scaleAlpha(outerArgb, end0);
            int out1 = scaleAlpha(outerArgb, end1);
            int in0 = scaleAlpha(innerArgb, end0);
            int in1 = scaleAlpha(innerArgb, end1);
            Vec3 o0 = center.add(Math.cos(a0) * outerRadius, 0.0, Math.sin(a0) * outerRadius);
            Vec3 o1 = center.add(Math.cos(a1) * outerRadius, 0.0, Math.sin(a1) * outerRadius);
            Vec3 i1 = center.add(Math.cos(a1) * inner, 0.0, Math.sin(a1) * inner);
            Vec3 i0 = center.add(Math.cos(a0) * inner, 0.0, Math.sin(a0) * inner);
            solidVertex(consumer, matrix, o0.x, o0.y, o0.z, out0);
            solidVertex(consumer, matrix, o1.x, o1.y, o1.z, out1);
            solidVertex(consumer, matrix, i1.x, i1.y, i1.z, in1);
            solidVertex(consumer, matrix, i0.x, i0.y, i0.z, in0);
        }
    }

    // 带贴图水平弧形刀光带（u 沿弧长从 u0 展开到 u1，v0 位于外刃、v1 位于内刃）。
    public static void texturedArcBand(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double innerRadius,
            double outerRadius,
            double startRadians,
            double sweepRadians,
            int segments,
            float u0,
            float v0,
            float u1,
            float v1,
            int innerArgb,
            int outerArgb,
            boolean fadeEnds
    ) {
        double inner = Math.max(0.0, innerRadius);
        if (segments < 1 || outerRadius <= inner + 1.0E-6 || Math.abs(sweepRadians) < 1.0E-6
                || (innerArgb == 0 && outerArgb == 0)) {
            return;
        }
        for (int i = 0; i < segments; i++) {
            float t0 = i / (float) segments;
            float t1 = (i + 1) / (float) segments;
            double a0 = startRadians + sweepRadians * t0;
            double a1 = startRadians + sweepRadians * t1;
            float uA = Mth.lerp(t0, u0, u1);
            float uB = Mth.lerp(t1, u0, u1);
            float end0 = fadeEnds ? (float) Math.sin(Math.PI * t0) : 1.0F;
            float end1 = fadeEnds ? (float) Math.sin(Math.PI * t1) : 1.0F;
            int out0 = scaleAlpha(outerArgb, end0);
            int out1 = scaleAlpha(outerArgb, end1);
            int in0 = scaleAlpha(innerArgb, end0);
            int in1 = scaleAlpha(innerArgb, end1);
            Vec3 o0 = center.add(Math.cos(a0) * outerRadius, 0.0, Math.sin(a0) * outerRadius);
            Vec3 o1 = center.add(Math.cos(a1) * outerRadius, 0.0, Math.sin(a1) * outerRadius);
            Vec3 i1 = center.add(Math.cos(a1) * inner, 0.0, Math.sin(a1) * inner);
            Vec3 i0 = center.add(Math.cos(a0) * inner, 0.0, Math.sin(a0) * inner);
            texturedVertex(consumer, pose, o0.x, o0.y, o0.z, uA, v0, out0);
            texturedVertex(consumer, pose, o1.x, o1.y, o1.z, uB, v0, out1);
            texturedVertex(consumer, pose, i1.x, i1.y, i1.z, uB, v1, in1);
            texturedVertex(consumer, pose, i0.x, i0.y, i0.z, uA, v1, in0);
        }
    }

    // 水平实心扇形预警/吐息区（从 center 沿 centerYawRadians 向左右展开 halfAngleRadians）。
    public static void solidSector(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double radius,
            double centerYawRadians,
            double halfAngleRadians,
            int segments,
            int centerArgb,
            int edgeArgb
    ) {
        if (segments < 1 || radius <= 1.0E-6 || halfAngleRadians <= 1.0E-6
                || ((centerArgb >>> 24) == 0 && (edgeArgb >>> 24) == 0)) {
            return;
        }
        double start = centerYawRadians - halfAngleRadians;
        double sweep = halfAngleRadians * 2.0;
        for (int i = 0; i < segments; i++) {
            double a0 = start + sweep * i / segments;
            double a1 = start + sweep * (i + 1) / segments;
            Vec3 e0 = center.add(Math.cos(a0) * radius, 0.0, Math.sin(a0) * radius);
            Vec3 e1 = center.add(Math.cos(a1) * radius, 0.0, Math.sin(a1) * radius);
            solidVertex(consumer, matrix, center.x, center.y, center.z, centerArgb);
            solidVertex(consumer, matrix, e0.x, e0.y, e0.z, edgeArgb);
            solidVertex(consumer, matrix, e1.x, e1.y, e1.z, edgeArgb);
            solidVertex(consumer, matrix, center.x, center.y, center.z, centerArgb);
        }
    }

    // 贴地直线冲锋/激光路径预警框（包含半透明底面、双侧高亮边线与随 phase 前进的 V 形指示箭头）。
    public static void solidLineTelegraph(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 from,
            Vec3 to,
            double halfWidth,
            float arrowPhase,
            int fillArgb,
            int borderArgb
    ) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4 || halfWidth <= 1.0E-6) {
            return;
        }
        double fx = dx / len;
        double fz = dz / len;
        Vec3 side = new Vec3(-fz * halfWidth, 0.0, fx * halfWidth);
        Vec3 border = side.scale(0.12);

        solidQuad(consumer, matrix, from.add(side), to.add(side), to.subtract(side), from.subtract(side), fillArgb);
        solidQuad(consumer, matrix, from.add(side), to.add(side), to.add(side).subtract(border), from.add(side).subtract(border), borderArgb);
        solidQuad(consumer, matrix, from.subtract(side), to.subtract(side), to.subtract(side).add(border), from.subtract(side).add(border), borderArgb);

        double spacing = 2.2;
        double shift = ((arrowPhase % 1.0F) + 1.0F) % 1.0F * spacing;
        double dy = to.y - from.y;
        Vec3 fwd = new Vec3(fx, 0.0, fz);
        for (double d = shift; d < len; d += spacing) {
            double t = d / len;
            Vec3 base = new Vec3(from.x + dx * t, from.y + dy * t + 0.01, from.z + dz * t);
            Vec3 tip = base.add(fwd.scale(Math.min(0.85, halfWidth * 0.85)));
            Vec3 back = fwd.scale(-0.18);
            Vec3 wing = side.scale(0.7);
            int arrowArgb = scaleAlpha(borderArgb, (float) Math.sin(Math.PI * t) * 0.8F);
            solidQuad(consumer, matrix, base.add(wing), tip, tip.add(back), base.add(wing).add(back), arrowArgb);
            solidQuad(consumer, matrix, base.subtract(wing), tip, tip.add(back), base.subtract(wing).add(back), arrowArgb);
        }
    }

    // ==================== 竖直立面公告板与贴地形面片 ====================

    // 仅绕竖轴（Y 轴）朝向相机的带贴图立面公告板（base 为底边中心，常用于裂隙、火焰柱与能量光门）。
    public static void texturedUprightBillboard(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 cameraPos,
            Vec3 base,
            double halfWidth,
            double height,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb,
            boolean doubleSided
    ) {
        if (halfWidth <= 1.0E-6 || Math.abs(height) <= 1.0E-6 || argb == 0) {
            return;
        }
        double dx = cameraPos.x - base.x;
        double dz = cameraPos.z - base.z;
        Vec3 right = (dx * dx + dz * dz < 1.0E-6)
                ? AXIS_X
                : new Vec3(-dz, 0.0, dx).normalize();
        Vec3 offset = right.scale(halfWidth);
        Vec3 tl = base.subtract(offset).add(0.0, height, 0.0);
        Vec3 tr = base.add(offset).add(0.0, height, 0.0);
        Vec3 br = base.add(offset);
        Vec3 bl = base.subtract(offset);
        texturedQuad(consumer, pose, tl, tr, br, bl, u0, v0, u1, v1, argb, doubleSided);
    }

    // 按格子采样起伏地形的贴地无贴图纯色面片（groundYSampler 传入 (worldX, worldZ) 返回地面 Y）。
    public static void solidTerrainDecal(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double halfSize,
            int cells,
            double lift,
            DoubleBinaryOperator groundYSampler,
            int argb
    ) {
        if (cells < 1 || halfSize <= 1.0E-6 || (argb >>> 24) == 0 || groundYSampler == null) {
            return;
        }
        double[][] ys = sampleTerrainGrid(center, halfSize, cells, lift, groundYSampler);
        double step = (halfSize * 2.0) / cells;
        double minX = center.x - halfSize;
        double minZ = center.z - halfSize;
        for (int gz = 0; gz < cells; gz++) {
            double z0 = minZ + gz * step;
            double z1 = z0 + step;
            for (int gx = 0; gx < cells; gx++) {
                double x0 = minX + gx * step;
                double x1 = x0 + step;
                solidQuad(
                        consumer,
                        matrix,
                        new Vec3(x0, ys[gz][gx], z0),
                        new Vec3(x1, ys[gz][gx + 1], z0),
                        new Vec3(x1, ys[gz + 1][gx + 1], z1),
                        new Vec3(x0, ys[gz + 1][gx], z1),
                        argb
                );
            }
        }
    }

    // 按格子采样起伏地形的带贴图贴地裂纹/焦痕面片（自动避免斜坡与台阶悬空穿模）。
    public static void texturedTerrainDecal(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double halfSize,
            int cells,
            double lift,
            DoubleBinaryOperator groundYSampler,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb
    ) {
        if (cells < 1 || halfSize <= 1.0E-6 || argb == 0 || groundYSampler == null) {
            return;
        }
        double[][] ys = sampleTerrainGrid(center, halfSize, cells, lift, groundYSampler);
        double step = (halfSize * 2.0) / cells;
        double minX = center.x - halfSize;
        double minZ = center.z - halfSize;
        for (int gz = 0; gz < cells; gz++) {
            double z0 = minZ + gz * step;
            double z1 = z0 + step;
            float tv0 = Mth.lerp(gz / (float) cells, v0, v1);
            float tv1 = Mth.lerp((gz + 1) / (float) cells, v0, v1);
            for (int gx = 0; gx < cells; gx++) {
                double x0 = minX + gx * step;
                double x1 = x0 + step;
                float tu0 = Mth.lerp(gx / (float) cells, u0, u1);
                float tu1 = Mth.lerp((gx + 1) / (float) cells, u0, u1);
                texturedQuad(
                        consumer,
                        pose,
                        new Vec3(x0, ys[gz][gx], z0),
                        new Vec3(x1, ys[gz][gx + 1], z0),
                        new Vec3(x1, ys[gz + 1][gx + 1], z1),
                        new Vec3(x0, ys[gz + 1][gx], z1),
                        tu0,
                        tv0,
                        tu1,
                        tv1,
                        argb,
                        false
                );
            }
        }
    }

    // ==================== 螺旋带、圆锥与穹顶 ====================

    // 竖直上升的纯色多层螺旋风带/龙卷条带。
    public static void solidSpiral(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double bottomRadius,
            double topRadius,
            double height,
            int bands,
            double turns,
            double phaseRadians,
            double bandHeight,
            int steps,
            int argb
    ) {
        if (bands < 1 || steps < 2 || Math.abs(height) <= 1.0E-6 || (argb >>> 24) == 0) {
            return;
        }
        double bandGap = Math.PI * 2.0 / bands;
        for (int b = 0; b < bands; b++) {
            double baseAngle = phaseRadians + b * bandGap;
            for (int i = 0; i < steps; i++) {
                float t0 = i / (float) steps;
                float t1 = (i + 1) / (float) steps;
                double a0 = baseAngle + turns * Math.PI * 2.0 * t0;
                double a1 = baseAngle + turns * Math.PI * 2.0 * t1;
                double r0 = Mth.lerp(t0, bottomRadius, topRadius);
                double r1 = Mth.lerp(t1, bottomRadius, topRadius);
                double y0 = height * t0;
                double y1 = height * t1;
                int c0 = scaleAlpha(argb, (float) Math.sin(Math.PI * t0));
                int c1 = scaleAlpha(argb, (float) Math.sin(Math.PI * t1));
                Vec3 p0 = center.add(Math.cos(a0) * r0, y0, Math.sin(a0) * r0);
                Vec3 p1 = center.add(Math.cos(a1) * r1, y1, Math.sin(a1) * r1);
                solidVertex(consumer, matrix, p0.x, p0.y + bandHeight, p0.z, c0);
                solidVertex(consumer, matrix, p1.x, p1.y + bandHeight, p1.z, c1);
                solidVertex(consumer, matrix, p1.x, p1.y, p1.z, c1);
                solidVertex(consumer, matrix, p0.x, p0.y, p0.z, c0);
            }
        }
    }

    // 任意朝向的无贴图纯色圆锥（底面中心 base 半径 radius 指向尖端 tip，适合喷焰、冲击锥与棱刺）。
    public static void solidCone(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 base,
            Vec3 tip,
            double radius,
            int segments,
            int baseArgb,
            int tipArgb
    ) {
        Vec3 along = tip.subtract(base);
        if (segments < 3 || radius <= 1.0E-6 || along.lengthSqr() < 1.0E-8
                || ((baseArgb >>> 24) == 0 && (tipArgb >>> 24) == 0)) {
            return;
        }
        Vec3[] basis = perpendicularBasis(along);
        double step = Math.PI * 2.0 / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            Vec3 p0 = base.add(basis[0].scale(Math.cos(a0) * radius)).add(basis[1].scale(Math.sin(a0) * radius));
            Vec3 p1 = base.add(basis[0].scale(Math.cos(a1) * radius)).add(basis[1].scale(Math.sin(a1) * radius));
            solidVertex(consumer, matrix, tip.x, tip.y, tip.z, tipArgb);
            solidVertex(consumer, matrix, tip.x, tip.y, tip.z, tipArgb);
            solidVertex(consumer, matrix, p1.x, p1.y, p1.z, baseArgb);
            solidVertex(consumer, matrix, p0.x, p0.y, p0.z, baseArgb);
        }
    }

    // 任意朝向的带贴图圆锥（uRepeat 为绕圆周平铺次数，vTip/vBase 支持滚动）。
    public static void texturedCone(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 base,
            Vec3 tip,
            double radius,
            int segments,
            float uRepeat,
            float vTip,
            float vBase,
            int baseArgb,
            int tipArgb
    ) {
        Vec3 along = tip.subtract(base);
        if (segments < 3 || radius <= 1.0E-6 || along.lengthSqr() < 1.0E-8 || (baseArgb == 0 && tipArgb == 0)) {
            return;
        }
        Vec3[] basis = perpendicularBasis(along);
        double step = Math.PI * 2.0 / segments;
        float uStep = uRepeat / segments;
        for (int i = 0; i < segments; i++) {
            double a0 = i * step;
            double a1 = (i + 1) * step;
            float u0 = i * uStep;
            float u1 = (i + 1) * uStep;
            Vec3 p0 = base.add(basis[0].scale(Math.cos(a0) * radius)).add(basis[1].scale(Math.sin(a0) * radius));
            Vec3 p1 = base.add(basis[0].scale(Math.cos(a1) * radius)).add(basis[1].scale(Math.sin(a1) * radius));
            texturedVertex(consumer, pose, tip.x, tip.y, tip.z, (u0 + u1) * 0.5F, vTip, tipArgb);
            texturedVertex(consumer, pose, tip.x, tip.y, tip.z, (u0 + u1) * 0.5F, vTip, tipArgb);
            texturedVertex(consumer, pose, p1.x, p1.y, p1.z, u1, vBase, baseArgb);
            texturedVertex(consumer, pose, p0.x, p0.y, p0.z, u0, vBase, baseArgb);
        }
    }

    // 贴地上半球穹顶（底缘 bottomArgb 渐变至顶心 topArgb，常用于爆炸气浪与领域护盾罩）。
    public static void solidDome(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 center,
            double radius,
            int rings,
            int segments,
            int bottomArgb,
            int topArgb
    ) {
        if (rings < 2 || segments < 3 || radius <= 1.0E-6 || ((bottomArgb >>> 24) == 0 && (topArgb >>> 24) == 0)) {
            return;
        }
        double latStep = (Math.PI * 0.5) / rings;
        double lonStep = (Math.PI * 2.0) / segments;
        for (int lat = 0; lat < rings; lat++) {
            float k0 = lat / (float) rings;
            float k1 = (lat + 1) / (float) rings;
            int c0 = lerpArgb(bottomArgb, topArgb, k0);
            int c1 = lerpArgb(bottomArgb, topArgb, k1);
            double phi0 = lat * latStep;
            double phi1 = (lat + 1) * latStep;
            double y0 = Math.sin(phi0) * radius;
            double y1 = Math.sin(phi1) * radius;
            double r0 = Math.cos(phi0) * radius;
            double r1 = Math.cos(phi1) * radius;
            for (int lon = 0; lon < segments; lon++) {
                double t0 = lon * lonStep;
                double t1 = (lon + 1) * lonStep;
                Vec3 p00 = center.add(Math.cos(t0) * r0, y0, Math.sin(t0) * r0);
                Vec3 p01 = center.add(Math.cos(t1) * r0, y0, Math.sin(t1) * r0);
                Vec3 p11 = center.add(Math.cos(t1) * r1, y1, Math.sin(t1) * r1);
                Vec3 p10 = center.add(Math.cos(t0) * r1, y1, Math.sin(t0) * r1);
                solidGradientQuad(consumer, matrix, p10, p11, p01, p00, c1, c0);
            }
        }
    }

    // 贴地带贴图上半球穹顶（支持贴图纵向滚动 vScroll）。
    public static void texturedDome(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            Vec3 center,
            double radius,
            int rings,
            int segments,
            float uRepeat,
            float vScroll,
            int bottomArgb,
            int topArgb
    ) {
        if (rings < 2 || segments < 3 || radius <= 1.0E-6 || (bottomArgb == 0 && topArgb == 0)) {
            return;
        }
        double latStep = (Math.PI * 0.5) / rings;
        double lonStep = (Math.PI * 2.0) / segments;
        float uStep = uRepeat / segments;
        for (int lat = 0; lat < rings; lat++) {
            float k0 = lat / (float) rings;
            float k1 = (lat + 1) / (float) rings;
            int c0 = lerpArgb(bottomArgb, topArgb, k0);
            int c1 = lerpArgb(bottomArgb, topArgb, k1);
            float v0 = 1.0F - k0 + vScroll;
            float v1 = 1.0F - k1 + vScroll;
            double phi0 = lat * latStep;
            double phi1 = (lat + 1) * latStep;
            double y0 = Math.sin(phi0) * radius;
            double y1 = Math.sin(phi1) * radius;
            double r0 = Math.cos(phi0) * radius;
            double r1 = Math.cos(phi1) * radius;
            for (int lon = 0; lon < segments; lon++) {
                double t0 = lon * lonStep;
                double t1 = (lon + 1) * lonStep;
                float u0 = lon * uStep;
                float u1 = (lon + 1) * uStep;
                Vec3 p00 = center.add(Math.cos(t0) * r0, y0, Math.sin(t0) * r0);
                Vec3 p01 = center.add(Math.cos(t1) * r0, y0, Math.sin(t1) * r0);
                Vec3 p11 = center.add(Math.cos(t1) * r1, y1, Math.sin(t1) * r1);
                Vec3 p10 = center.add(Math.cos(t0) * r1, y1, Math.sin(t0) * r1);
                texturedGradientQuad(consumer, pose, p10, p11, p01, p00, u0, v1, u1, v0, c1, c0, false);
            }
        }
    }

    private static Vec3 ribbonTangent(Vec3[] points, int i, int n) {
        Vec3 dir;
        if (i == 0) {
            dir = points[1].subtract(points[0]);
        } else if (i == n - 1) {
            dir = points[n - 1].subtract(points[n - 2]);
        } else {
            dir = points[i + 1].subtract(points[i - 1]);
        }
        return dir.lengthSqr() < 1.0E-8 ? AXIS_Y : dir.normalize();
    }

    private static double[][] sampleTerrainGrid(Vec3 center, double halfSize, int cells, double lift, DoubleBinaryOperator sampler) {
        double[][] ys = new double[cells + 1][cells + 1];
        double step = (halfSize * 2.0) / cells;
        double minX = center.x - halfSize;
        double minZ = center.z - halfSize;
        for (int gz = 0; gz <= cells; gz++) {
            double wz = minZ + gz * step;
            for (int gx = 0; gx <= cells; gx++) {
                double wx = minX + gx * step;
                ys[gz][gx] = sampler.applyAsDouble(wx, wz) + lift;
            }
        }
        return ys;
    }

    private static int scaleAlpha(int argb, float factor) {
        int a = Mth.clamp(Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(factor, 0.0F, 1.0F)), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int lerpArgb(int argbA, int argbB, float t) {
        float k = Mth.clamp(t, 0.0F, 1.0F);
        int a = Math.round(Mth.lerp(k, (argbA >>> 24) & 0xFF, (argbB >>> 24) & 0xFF));
        int r = Math.round(Mth.lerp(k, (argbA >>> 16) & 0xFF, (argbB >>> 16) & 0xFF));
        int g = Math.round(Mth.lerp(k, (argbA >>> 8) & 0xFF, (argbB >>> 8) & 0xFF));
        int b = Math.round(Mth.lerp(k, argbA & 0xFF, argbB & 0xFF));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // 为任意单位方向轴构造稳定的正交参考单位向量，避免接近竖直轴时发生奇异。
    private static Vec3 perpendicularUnit(Vec3 unitAxis) {
        Vec3 reference = Math.abs(unitAxis.y) > 0.95 ? AXIS_X : AXIS_Y;
        return unitAxis.cross(reference).normalize();
    }
}
