package org.hp.hpslib.render;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// 统一封装中英混排自动换行、末行省略号截断及跨版本语言键存在性判断。
public final class TextWrapUtil {
    private static final String ELLIPSIS = "...";
    private static final String NO_LINE_START_CHARS = "、，。：；！？）》】」』”’％.,:;!?)]}%";
    private static final String NO_LINE_END_CHARS = "（《【「『“‘([";

    private TextWrapUtil() {
    }

    // 按指定像素宽度切分组件；纯非中日韩文本沿用原版按词换行，含中日韩文本时按字与连续数字/英文词组切分并避免标点孤立行首。
    public static List<FormattedCharSequence> split(Font font, Component text, int maxWidth) {
        if (text == null || maxWidth <= 0) {
            return List.of();
        }
        String raw = text.getString();
        if (raw.isEmpty()) {
            return List.of(FormattedCharSequence.EMPTY);
        }
        if (!containsCjk(raw)) {
            return font.split(text, maxWidth);
        }

        List<StyledChar> chars = collectStyledChars(text);
        if (chars.isEmpty()) {
            return List.of(FormattedCharSequence.EMPTY);
        }
        List<List<StyledChar>> tokens = tokenize(chars);
        return packLines(font, tokens, maxWidth);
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
        List<FormattedCharSequence> lines = split(font, text, maxWidth);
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
        List<FormattedCharSequence> lines = split(font, text, maxWidth);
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
        return Math.max(1, split(font, text, maxWidth).size());
    }

    // 判断语言键在当前资源包中是否存在翻译。
    public static boolean hasTranslation(String key) {
        return key != null && !key.isEmpty() && Language.getInstance().has(key);
    }

    private static boolean containsCjk(String text) {
        for (int index = 0; index < text.length(); ) {
            int codePoint = text.codePointAt(index);
            index += Character.charCount(codePoint);
            if (isCjk(codePoint)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCjk(int codePoint) {
        Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        return script == Character.UnicodeScript.HAN
                || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA
                || script == Character.UnicodeScript.HANGUL
                || (codePoint >= 0x3000 && codePoint <= 0x303F)
                || (codePoint >= 0xFF00 && codePoint <= 0xFFEF);
    }

    private static List<StyledChar> collectStyledChars(Component text) {
        List<StyledChar> result = new ArrayList<>();
        text.visit((style, content) -> {
            StringDecomposer.iterateFormatted(content, style, (index, resolvedStyle, codePoint) -> {
                if (codePoint != '\r') {
                    result.add(new StyledChar(codePoint, resolvedStyle));
                }
                return true;
            });
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    // 将字符流聚合为原子词元：数字/拉丁字母短词整体保留，并应用中文排版避头尾规则。
    private static List<List<StyledChar>> tokenize(List<StyledChar> chars) {
        List<List<StyledChar>> rawTokens = new ArrayList<>();
        int index = 0;
        int size = chars.size();
        while (index < size) {
            StyledChar current = chars.get(index);
            int cp = current.codePoint();
            if (cp == '\n') {
                rawTokens.add(List.of(current));
                index++;
                continue;
            }
            if (isAsciiWordPart(cp)) {
                List<StyledChar> word = new ArrayList<>();
                while (index < size && isAsciiWordPart(chars.get(index).codePoint())) {
                    word.add(chars.get(index));
                    index++;
                }
                rawTokens.add(word);
                continue;
            }
            rawTokens.add(List.of(current));
            index++;
        }

        List<List<StyledChar>> merged = new ArrayList<>(rawTokens.size());
        for (int i = 0; i < rawTokens.size(); i++) {
            List<StyledChar> token = rawTokens.get(i);
            if (token.size() == 1 && token.get(0).codePoint() == '\n') {
                merged.add(token);
                continue;
            }
            if (token.size() == 1 && isNoLineStart(token.get(0).codePoint()) && !merged.isEmpty()) {
                List<StyledChar> prev = merged.get(merged.size() - 1);
                if (!(prev.size() == 1 && prev.get(0).codePoint() == '\n')) {
                    List<StyledChar> combined = new ArrayList<>(prev.size() + 1);
                    combined.addAll(prev);
                    combined.add(token.get(0));
                    merged.set(merged.size() - 1, combined);
                    continue;
                }
            }
            if (token.size() == 1 && isNoLineEnd(token.get(0).codePoint()) && i + 1 < rawTokens.size()) {
                List<StyledChar> combined = new ArrayList<>();
                combined.add(token.get(0));
                while (i + 1 < rawTokens.size()) {
                    List<StyledChar> next = rawTokens.get(i + 1);
                    if (next.size() == 1 && next.get(0).codePoint() == '\n') {
                        break;
                    }
                    combined.addAll(next);
                    i++;
                    if (!(next.size() == 1 && isNoLineEnd(next.get(0).codePoint()))) {
                        break;
                    }
                }
                merged.add(combined);
                continue;
            }
            merged.add(token);
        }
        return merged;
    }

    private static List<FormattedCharSequence> packLines(Font font, List<List<StyledChar>> tokens, int maxWidth) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        List<StyledChar> currentLine = new ArrayList<>();
        int currentWidth = 0;

        for (List<StyledChar> token : tokens) {
            if (token.size() == 1 && token.get(0).codePoint() == '\n') {
                lines.add(toSequence(currentLine));
                currentLine = new ArrayList<>();
                currentWidth = 0;
                continue;
            }

            // 行首忽略多余的纯空格。
            if (currentLine.isEmpty() && token.size() == 1 && token.get(0).codePoint() == ' ') {
                continue;
            }

            int tokenWidth = measureWidth(font, token);
            if (!currentLine.isEmpty() && currentWidth + tokenWidth > maxWidth) {
                trimTrailingSpaces(currentLine);
                lines.add(toSequence(currentLine));
                currentLine = new ArrayList<>();
                currentWidth = 0;
                if (token.size() == 1 && token.get(0).codePoint() == ' ') {
                    continue;
                }
            }

            // 单个超长词元超过整行宽度时按单字符兜底切分，防止横向溢出。
            if (currentLine.isEmpty() && tokenWidth > maxWidth && token.size() > 1) {
                for (StyledChar ch : token) {
                    int charWidth = measureCharWidth(font, ch);
                    if (!currentLine.isEmpty() && currentWidth + charWidth > maxWidth) {
                        lines.add(toSequence(currentLine));
                        currentLine = new ArrayList<>();
                        currentWidth = 0;
                    }
                    currentLine.add(ch);
                    currentWidth += charWidth;
                }
                continue;
            }

            currentLine.addAll(token);
            currentWidth += tokenWidth;
        }

        if (!currentLine.isEmpty()) {
            trimTrailingSpaces(currentLine);
            lines.add(toSequence(currentLine));
        }
        return lines.isEmpty() ? List.of(FormattedCharSequence.EMPTY) : lines;
    }

    private static void trimTrailingSpaces(List<StyledChar> line) {
        while (!line.isEmpty() && line.get(line.size() - 1).codePoint() == ' ') {
            line.remove(line.size() - 1);
        }
    }

    private static int measureWidth(Font font, List<StyledChar> chars) {
        return font.width(toSequence(chars));
    }

    private static int measureCharWidth(Font font, StyledChar ch) {
        return font.width(sink -> sink.accept(0, ch.style(), ch.codePoint()));
    }

    private static FormattedCharSequence toSequence(List<StyledChar> chars) {
        if (chars.isEmpty()) {
            return FormattedCharSequence.EMPTY;
        }
        List<StyledChar> copy = List.copyOf(chars);
        return sink -> {
            for (int index = 0; index < copy.size(); index++) {
                StyledChar ch = copy.get(index);
                if (!sink.accept(index, ch.style(), ch.codePoint())) {
                    return false;
                }
            }
            return true;
        };
    }

    private static boolean isAsciiWordPart(int cp) {
        return (cp >= '0' && cp <= '9')
                || (cp >= 'A' && cp <= 'Z')
                || (cp >= 'a' && cp <= 'z')
                || cp == '+' || cp == '-' || cp == '–' || cp == '.' || cp == '%' || cp == '×' || cp == '/';
    }

    private static boolean isNoLineStart(int cp) {
        return cp <= 0xFFFF && NO_LINE_START_CHARS.indexOf((char) cp) >= 0;
    }

    private static boolean isNoLineEnd(int cp) {
        return cp <= 0xFFFF && NO_LINE_END_CHARS.indexOf((char) cp) >= 0;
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

    private record StyledChar(int codePoint, Style style) {
    }
}
