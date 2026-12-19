package com.campus.trading.common.text;

public final class TextTruncator {

    private TextTruncator() {
    }

    public static String truncate(String raw, int maxCodeUnits) {
        if (raw == null) {
            return null;
        }
        if (maxCodeUnits <= 0) {
            return "";
        }
        if (raw.length() <= maxCodeUnits) {
            return raw;
        }
        int cut = maxCodeUnits;
        if (Character.isHighSurrogate(raw.charAt(cut - 1))) {
            cut--;
        }
        return raw.substring(0, cut);
    }

    public static String truncateWithEllipsis(String raw, int maxContentUnits) {
        if (raw == null) {
            return null;
        }
        if (raw.length() <= maxContentUnits) {
            return raw;
        }
        return truncate(raw, maxContentUnits) + "...";
    }
}
