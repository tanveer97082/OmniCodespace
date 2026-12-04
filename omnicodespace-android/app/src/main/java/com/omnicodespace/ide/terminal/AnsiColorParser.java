package com.omnicodespace.ide.terminal;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import androidx.annotation.NonNull;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java ANSI SGR Escape Sequence Parser for NativeTerminalView.
 * Converts standard terminal ANSI color codes (\u001B[31m, \u001B[1;32m, etc.)
 * into Android SpannableStringBuilder spans for hardware-accelerated RecyclerView rendering.
 */
public final class AnsiColorParser {

    private static final Pattern ANSI_SGR_PATTERN = Pattern.compile("\u001B\\[([0-9;]*)m");

    private static final int COLOR_DEFAULT = Color.parseColor("#FFFFFF");
    private static final int COLOR_ERROR = Color.parseColor("#CE9178");

    private AnsiColorParser() {}

    @NonNull
    public static SpannableStringBuilder parse(@NonNull String rawLine, boolean isStderr) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        int currentColor = isStderr ? COLOR_ERROR : COLOR_DEFAULT;
        boolean bold = false;

        Matcher matcher = ANSI_SGR_PATTERN.matcher(rawLine);
        int lastEnd = 0;

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                appendStyled(out, rawLine.substring(lastEnd, matcher.start()), currentColor, bold);
            }

            String codesStr = matcher.group(1);
            if (codesStr == null || codesStr.isEmpty() || codesStr.equals("0")) {
                currentColor = isStderr ? COLOR_ERROR : COLOR_DEFAULT;
                bold = false;
            } else {
                String[] codes = codesStr.split(";");
                for (String codeText : codes) {
                    int code;
                    try {
                        code = Integer.parseInt(codeText);
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    if (code == 0) {
                        currentColor = isStderr ? COLOR_ERROR : COLOR_DEFAULT;
                        bold = false;
                    } else if (code == 1) {
                        bold = true;
                    } else if (code == 22) {
                        bold = false;
                    } else {
                        int mapped = mapAnsiForeground(code);
                        if (mapped != 0) {
                            currentColor = mapped;
                        }
                    }
                }
            }
            lastEnd = matcher.end();
        }

        if (lastEnd < rawLine.length()) {
            appendStyled(out, rawLine.substring(lastEnd), currentColor, bold);
        }

        return out;
    }

    private static void appendStyled(SpannableStringBuilder builder, String text, int color, boolean bold) {
        int start = builder.length();
        builder.append(text);
        int end = builder.length();
        builder.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) {
            builder.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static int mapAnsiForeground(int code) {
        return switch (code) {
            case 30 -> Color.parseColor("#6E6E6E");
            case 31, 91 -> Color.parseColor("#F44747");
            case 32, 92 -> Color.parseColor("#6A9955");
            case 33, 93 -> Color.parseColor("#DCDCAA");
            case 34, 94 -> Color.parseColor("#569CD6");
            case 35, 95 -> Color.parseColor("#C586C0");
            case 36, 96 -> Color.parseColor("#4EC9B0");
            case 37, 97 -> Color.parseColor("#FFFFFF");
            case 90 -> Color.parseColor("#808080");
            default -> 0;
        };
    }
}
