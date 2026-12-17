package com.example.picpdf.utils;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ phân tích Markdown thuần Java dành cho tin nhắn Trợ lý AI:
 * - Tách riêng các khối code (```lang ... ```) để hiển thị thành thẻ code có nút Copy.
 * - Định dạng văn bản: tiêu đề (#, ##, ###), danh sách (-, *, 1.), in đậm (**), in nghiêng (*),
 *   gạch ngang (~~) và mã nội dòng (`code`).
 */
public final class MarkdownRenderer {

    private MarkdownRenderer() {}

    public static final class Block {
        public enum Type { TEXT, CODE }

        @NonNull
        public final Type type;
        @NonNull
        public final String content;
        @NonNull
        public final String language;

        private Block(@NonNull Type type, @NonNull String content, @NonNull String language) {
            this.type = type;
            this.content = content;
            this.language = language;
        }

        public static Block text(@NonNull String text) {
            return new Block(Type.TEXT, text, "");
        }

        public static Block code(@NonNull String language, @NonNull String code) {
            return new Block(Type.CODE, code, language);
        }
    }

    // Khớp khối code dạng ```lang\n...\n``` (hỗ trợ cả trường hợp cuối chuỗi không xuống dòng)
    private static final Pattern CODE_FENCE_PATTERN =
            Pattern.compile("```([a-zA-Z0-9_+\\-#.]*)\\s*\\r?\\n([\\s\\S]*?)```");

    // Khớp định dạng nội dòng: `code`, ***bold+italic***, **bold**, ~~strike~~, *italic*
    private static final Pattern INLINE_PATTERN = Pattern.compile(
            "`([^`\\n]+)`"
                    + "|\\*\\*\\*(.+?)\\*\\*\\*"
                    + "|\\*\\*(.+?)\\*\\*"
                    + "|~~(.+?)~~"
                    + "|(?<!\\*)\\*([^\\s*](?:[^*]*?[^\\s*])?)\\*(?!\\*)"
    );

    private static final Pattern HEADING_PATTERN = Pattern.compile("^(#{1,3})\\s+(.*)$");
    private static final Pattern BULLET_PATTERN = Pattern.compile("^\\s*[-*+]\\s+(.*)$");
    private static final Pattern NUMBERED_PATTERN = Pattern.compile("^\\s*(\\d+\\.)\\s+(.*)$");

    /**
     * Tách chuỗi Markdown thành danh sách các khối TEXT và CODE theo đúng thứ tự xuất hiện.
     */
    @NonNull
    public static List<Block> parseBlocks(@NonNull String markdown) {
        List<Block> blocks = new ArrayList<>();
        Matcher matcher = CODE_FENCE_PATTERN.matcher(markdown);
        int lastEnd = 0;

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                String before = markdown.substring(lastEnd, matcher.start()).trim();
                if (!before.isEmpty()) {
                    blocks.add(Block.text(before));
                }
            }
            String lang = matcher.group(1) != null ? matcher.group(1).trim() : "";
            String code = matcher.group(2) != null ? stripTrailingNewline(matcher.group(2)) : "";
            blocks.add(Block.code(lang, code));
            lastEnd = matcher.end();
        }

        if (lastEnd < markdown.length()) {
            String remaining = markdown.substring(lastEnd).trim();
            if (!remaining.isEmpty()) {
                blocks.add(Block.text(remaining));
            }
        }

        if (blocks.isEmpty()) {
            blocks.add(Block.text(markdown));
        }
        return blocks;
    }

    /**
     * Chuyển một đoạn văn bản Markdown (không chứa khối ```) thành Spannable để gắn vào TextView.
     */
    @NonNull
    public static CharSequence formatTextBlock(@NonNull String textBlock,
                                               @ColorInt int inlineCodeBgColor,
                                               int listIndentPx) {
        SpannableStringBuilder result = new SpannableStringBuilder();
        String[] lines = textBlock.split("\\r?\\n", -1);

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lineStart = result.length();

            Matcher headingMatcher = HEADING_PATTERN.matcher(line);
            Matcher bulletMatcher = BULLET_PATTERN.matcher(line);
            Matcher numberedMatcher = NUMBERED_PATTERN.matcher(line);

            if (headingMatcher.matches()) {
                int level = headingMatcher.group(1) != null ? headingMatcher.group(1).length() : 2;
                String headingContent = headingMatcher.group(2) != null ? headingMatcher.group(2) : "";
                appendInlineFormatted(result, headingContent, inlineCodeBgColor);

                float scale = level == 1 ? 1.25f : (level == 2 ? 1.15f : 1.08f);
                result.setSpan(new StyleSpan(Typeface.BOLD), lineStart, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                result.setSpan(new RelativeSizeSpan(scale), lineStart, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (bulletMatcher.matches()) {
                String itemContent = bulletMatcher.group(1) != null ? bulletMatcher.group(1) : "";
                result.append("• ");
                appendInlineFormatted(result, itemContent, inlineCodeBgColor);
                result.setSpan(
                        new LeadingMarginSpan.Standard(listIndentPx, listIndentPx + listIndentPx / 2),
                        lineStart,
                        result.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            } else if (numberedMatcher.matches()) {
                String numberPrefix = numberedMatcher.group(1) != null ? numberedMatcher.group(1) : "1.";
                String itemContent = numberedMatcher.group(2) != null ? numberedMatcher.group(2) : "";
                int numStart = result.length();
                result.append(numberPrefix).append(" ");
                result.setSpan(new StyleSpan(Typeface.BOLD), numStart, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                appendInlineFormatted(result, itemContent, inlineCodeBgColor);
                result.setSpan(
                        new LeadingMarginSpan.Standard(listIndentPx, listIndentPx + listIndentPx),
                        lineStart,
                        result.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            } else {
                appendInlineFormatted(result, line, inlineCodeBgColor);
            }

            if (i < lines.length - 1) {
                result.append('\n');
            }
        }
        return result;
    }

    private static void appendInlineFormatted(@NonNull SpannableStringBuilder builder,
                                              @NonNull String line,
                                              @ColorInt int inlineCodeBgColor) {
        Matcher matcher = INLINE_PATTERN.matcher(line);
        int lastEnd = 0;

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                builder.append(line, lastEnd, matcher.start());
            }

            int spanStart = builder.length();
            if (matcher.group(1) != null) {
                // Mã nội dòng `code`
                builder.append(" ").append(matcher.group(1)).append(" ");
                builder.setSpan(new TypefaceSpan("monospace"), spanStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                builder.setSpan(new BackgroundColorSpan(inlineCodeBgColor), spanStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(2) != null) {
                // ***In đậm + nghiêng***
                builder.append(matcher.group(2));
                builder.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), spanStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(3) != null) {
                // **In đậm**
                builder.append(matcher.group(3));
                builder.setSpan(new StyleSpan(Typeface.BOLD), spanStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(4) != null) {
                // ~~Gạch ngang~~
                builder.append(matcher.group(4));
                builder.setSpan(new StrikethroughSpan(), spanStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(5) != null) {
                // *In nghiêng*
                builder.append(matcher.group(5));
                builder.setSpan(new StyleSpan(Typeface.ITALIC), spanStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }

            lastEnd = matcher.end();
        }

        if (lastEnd < line.length()) {
            builder.append(line, lastEnd, line.length());
        }
    }

    @NonNull
    private static String stripTrailingNewline(@NonNull String s) {
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == '\n' || s.charAt(end - 1) == '\r')) {
            end--;
        }
        return s.substring(0, end);
    }
}
