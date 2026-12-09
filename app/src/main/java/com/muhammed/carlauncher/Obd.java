package com.muhammed.carlauncher;

import java.util.ArrayList;
import java.util.List;

/** Pure parsing of ELM327 replies (no Android code, so it can be tested on a computer). */
public final class Obd {
    private Obd() {}

    /** Returns the data bytes after "41 pid", or null. */
    public static int[] data(String reply, int pid) {
        if (reply == null) return null;
        String head = String.format("41%02X", pid);
        for (String line : reply.toUpperCase().split("[\r\n]+")) {
            String s = line.replace(" ", "").trim();
            int i = s.indexOf(head);
            if (i < 0) continue;
            String rest = s.substring(i + 4);
            if (!rest.matches("[0-9A-F]*") || rest.length() < 2) continue;
            int[] out = new int[rest.length() / 2];
            for (int k = 0; k < out.length; k++) out[k] = Integer.parseInt(rest.substring(k * 2, k * 2 + 2), 16);
            return out;
        }
        return null;
    }

    /** Adds the PIDs flagged in a 0100/0120/0140 answer to the set. */
    public static void supported(String reply, int base, java.util.Set<Integer> set) {
        int[] d = data(reply, base);
        if (d == null || d.length < 4) return;
        long bits = ((long) d[0] << 24) | (d[1] << 16) | (d[2] << 8) | d[3];
        for (int i = 0; i < 32; i++) if ((bits & (1L << (31 - i))) != 0) set.add(base + i + 1);
    }

    /** Stored fault codes from a mode 03 answer. can = protocol 6..9 (first byte after 43 is a count). */
    public static List<String> codes(String reply, boolean can) {
        List<String> out = new ArrayList<String>();
        if (reply == null) return out;
        List<String> messages = new ArrayList<String>();
        StringBuilder multi = new StringBuilder();
        for (String line : reply.toUpperCase().split("[\r\n]+")) {
            String s = line.replace(" ", "").trim();
            if (s.matches("[0-9A-F]:[0-9A-F]+")) multi.append(s.substring(2));
            else if (s.startsWith("43") && s.matches("[0-9A-F]+")) messages.add(s);
        }
        if (multi.length() > 0) messages.add(multi.toString());
        for (String m : messages) {
            if (!m.startsWith("43")) continue;
            int start = 2, max = 99;
            if (can) {
                if (m.length() < 4) continue;
                max = Integer.parseInt(m.substring(2, 4), 16);
                start = 4;
            }
            for (int i = start, n = 0; i + 4 <= m.length() && n < max; i += 4, n++) {
                int v = Integer.parseInt(m.substring(i, i + 4), 16);
                if (v == 0) continue;
                String code = "" + "PCBU".charAt(v >> 14) + ((v >> 12) & 3) + String.format("%03X", v & 0xFFF);
                if (!out.contains(code)) out.add(code);
            }
        }
        return out;
    }

    /** Rough gear estimate from engine speed / road speed (5 speed automatic). 0 = unknown. */
    public static int gear(int rpm, int kmh) {
        if (kmh < 5 || rpm < 500) return 0;
        float r = rpm / (float) kmh;
        if (r > 95) return 1;
        if (r > 59) return 2;
        if (r > 41) return 3;
        if (r > 31) return 4;
        return 5;
    }

    public static String explain(String code) {
        if (code.startsWith("P030")) return "تقطيع احتراق (Misfire): افحص البواجي والكويلات";
        if (code.equals("P0420") || code.equals("P0430")) return "كفاءة دبة التلوث ضعيفة: افحص الحساسات والدبة";
        if (code.equals("P0171") || code.equals("P0174")) return "خليط فقير: افحص تهريب الهوا وفلتره";
        if (code.equals("P0128")) return "الحرارة ما عم توصل: غالباً بلف الحرارة";
        if (code.startsWith("P044") || code.startsWith("P045")) return "تهريب أبخرة البنزين: تأكد من غطا البنزين";
        if (code.startsWith("P013") || code.startsWith("P014")) return "حساس أكسجين";
        if (code.startsWith("P07")) return "مشكلة بالجير: افحص زيت الجير";
        return "اعرضه على الميكانيكي";
    }

    /** Values shown on the details screen, in this order. */
    public static final int[] EXTRA = {0x0C, 0x0D, 0x05, 0x2F, 0x04, 0x11, 0x0F, 0x46, 0x5C, 0x0B, 0x33, 0x10, 0x0E,
            0x06, 0x07, 0x42, 0x1F, 0x21, 0x31};

    /** "icon value unit" for a PID answer, or null if unknown or too short. */
    public static String value(int pid, int[] d) {
        if (d == null || d.length < 1) return null;
        int a = d[0];
        int ab = d.length > 1 ? a * 256 + d[1] : -1;
        switch (pid) {
            case 0x04: return "\uD83D\uDCAA " + a * 100 / 255 + " %";
            case 0x05: return "\uD83C\uDF21 " + (a - 40) + " °C";
            case 0x06: return "\u2696 " + (a - 128) * 100 / 128 + " % S";
            case 0x07: return "\u2696 " + (a - 128) * 100 / 128 + " % L";
            case 0x0B: return "\uD83C\uDF00 " + a + " kPa";
            case 0x0C: return ab < 0 ? null : "\u2699 " + ab / 4 + " rpm";
            case 0x0D: return "\uD83D\uDE97 " + a + " km/h";
            case 0x0E: return "\u26A1 " + (a / 2 - 64) + " °";
            case 0x0F: return "\uD83D\uDCA8 " + (a - 40) + " °C";
            case 0x10: return ab < 0 ? null : "\uD83C\uDF2C " + ab / 100 + " g/s";
            case 0x11: return "\uD83D\uDC63 " + a * 100 / 255 + " %";
            case 0x1F: return ab < 0 ? null : "\u23F1 " + ab / 60 + " min";
            case 0x21: return ab < 0 ? null : "\u26A0 " + ab + " km";
            case 0x2F: return "\u26FD " + a * 100 / 255 + " %";
            case 0x31: return ab < 0 ? null : "\u267B " + ab + " km";
            case 0x33: return "\u26F0 " + a + " kPa";
            case 0x42: return ab < 0 ? null : "\uD83D\uDD0C " + ab / 1000 + "." + (ab % 1000) / 100 + " V";
            case 0x46: return "\u2600 " + (a - 40) + " °C";
            case 0x5C: return "\uD83D\uDEE2 " + (a - 40) + " °C";
            default: return null;
        }
    }

    public static String name(int pid) {
        switch (pid) {
            case 0x04: return "حمل المحرك";
            case 0x05: return "حرارة ماء المحرك";
            case 0x06: return "تعديل الوقود القصير";
            case 0x07: return "تعديل الوقود الطويل";
            case 0x0B: return "ضغط السحب";
            case 0x0C: return "دورات المحرك";
            case 0x0D: return "السرعة";
            case 0x0E: return "توقيت الإشعال";
            case 0x0F: return "حرارة هواء السحب";
            case 0x10: return "تدفق الهواء";
            case 0x11: return "دواسة / بوابة الوقود";
            case 0x1F: return "وقت تشغيل المحرك";
            case 0x21: return "المسافة ولمبة المحرك شغالة";
            case 0x2F: return "مستوى البنزين";
            case 0x31: return "المسافة من آخر مسح أعطال";
            case 0x33: return "الضغط الجوي";
            case 0x42: return "فولت كمبيوتر السيارة";
            case 0x46: return "حرارة الجو";
            case 0x5C: return "حرارة الزيت";
            default: return "";
        }
    }
}
