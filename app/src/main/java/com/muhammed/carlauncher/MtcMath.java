package com.muhammed.carlauncher;

/** Numbers the Microntek unit expects (no Android code, tested on a computer). */
final class MtcMath {
    private MtcMath() {
    }

    /** The unit's volume curve: shown level (0..max) to the value sent to the audio chip (0..100). */
    static int realVolume(int level, int max) {
        float f = 100f * level / max;
        if (f < 20f) return (int) (f * 3f / 2f);
        if (f < 50f) return (int) (f + 10f);
        return (int) (20f + f * 4f / 5f);
    }

    /** Transaction numbers of the unit's Bluetooth service: {play/pause, previous, next} for API 1..4. */
    static int[] btCodes(int api) {
        if (api >= 4) return new int[]{15, 17, 18};
        if (api == 3) return new int[]{14, 16, 17};
        return new int[]{9, 11, 12};
    }

    /** API level from a system app file name such as "..HCT3C..apk"; 0 = no hint. */
    static int apiFromFileName(String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)HCT(\\d+)(\\D)").matcher(name);
        if (!m.find()) return 0;
        int v = Integer.parseInt(m.group(1));
        if (v >= 4) return 4;
        if (v == 3) return m.group(2).equalsIgnoreCase("C") ? 4 : 3;
        return 0;
    }
}
