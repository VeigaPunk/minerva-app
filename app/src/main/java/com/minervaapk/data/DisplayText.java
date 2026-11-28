package com.minervaapk.data;

final class DisplayText {
    private DisplayText() {}

    static String clean(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.isISOControl(cp)) {
                space = out.length() != 0;
            } else if (!(cp >= 0x202a && cp <= 0x202e) && !(cp >= 0x2066 && cp <= 0x2069)) {
                if (space) out.append(' ');
                out.appendCodePoint(cp);
                space = false;
            }
        }
        return out.toString();
    }
}
