package org.hp.hpjlib.render;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

// 统一封装多行换行绘制、末行省略号截断及跨版本语言键存在性判断。
public final class TextWrapUtil {
    private static final String ELLIPSIS = "...";

    private TextWrapUtil() {
    }

    // 按指定宽度自动换行绘制文本并限制最大行数，返回实际绘制行数。
    public static int drawWrapped(
            GuiGraphicsExtractor guiGraphics,
            Font font,
            Component text,
            int x,
            int y,
            int maxWidth,
            int lineHeight,
            int color,
            int maxLines
    ) {
        if (maxLines <= 0 || maxWidth <= 0 || text == null) {
            return 0;
        }
        List<FormattedCharSequence> lines = font.split(text, maxWidth);
        int linesToDraw = Math.min(lines.size(), maxLines);
        for (int index = 0; index < linesToDraw; index++) {
            guiGraphics.text(font, lines.get(index), x, y + index * lineHeight, color, false);
        }
        return linesToDraw;
    }

    // 按指定宽度自动换行绘制文本，超出最大行数时在末行末尾追加省略号。
    public static int drawWrappedEllipsis(
            GuiGraphicsExtractor guiGraphics,
            Font font,
            Component text,
            int x,
            int y,
            int maxWidth,
            int lineHeight,
            int color,
            int maxLines
    ) {
        if (maxLines <= 0 || maxWidth <= 0 || text == null) {
            return 0;
        }
        List<FormattedCharSequence> lines = font.split(text, maxWidth);
        if (lines.size() <= maxLines) {
            for (int index = 0; index < lines.size(); index++) {
                guiGraphics.text(font, lines.get(index), x, y + index * lineHeight, color, false);
            }
            return lines.size();
        }
        for (int index = 0; index < maxLines - 1; index++) {
            guiGraphics.text(font, lines.get(index), x, y + index * lineHeight, color, false);
        }
        String truncated = truncateLine(font, extractPlainText(lines.get(maxLines - 1)), maxWidth);
        guiGraphics.text(font, truncated, x, y + (maxLines - 1) * lineHeight, color, false);
        return maxLines;
    }

    // 计算文本按指定宽度换行后的行数，至少返回 1。
    public static int lineCount(Font font, Component text, int maxWidth) {
        if (text == null || maxWidth <= 0) {
            return 1;
        }
        return Math.max(1, font.split(text, maxWidth).size());
    }

    // 判断语言键在当前资源包中是否存在翻译。
    public static boolean hasTranslation(String key) {
        return key != null && !key.isEmpty() && Language.getInstance().has(key);
    }

    private static String extractPlainText(FormattedCharSequence sequence) {
        StringBuilder builder = new StringBuilder();
        sequence.accept((index, style, codePoint) -> {
            builder.appendCodePoint(codePoint);
            return true;
        });
        return builder.toString();
    }

    private static String truncateLine(Font font, String text, int maxWidth) {
        int ellipsisWidth = font.width(ELLIPSIS);
        if (maxWidth <= ellipsisWidth) {
            return ELLIPSIS;
        }
        String trimmed = font.plainSubstrByWidth(text, maxWidth - ellipsisWidth).trim();
        return trimmed + ELLIPSIS;
    }
}
