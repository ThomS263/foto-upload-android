package at.fotoupload.app;

import java.util.Locale;

final class HostPolicy {
    private HostPolicy() { }

    static boolean isPrivateHttpHost(String host) {
        if (host == null) return false;
        String value = host.toLowerCase(Locale.ROOT);
        if (value.equals("localhost") || value.endsWith(".local") || value.endsWith(".lan")
            || value.equals("::1") || value.startsWith("fc") || value.startsWith("fd")
            || value.startsWith("fe80:")) return true;
        String[] parts = value.split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            int c = Integer.parseInt(parts[2]);
            int d = Integer.parseInt(parts[3]);
            if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) {
                return false;
            }
            return a == 10 || a == 127 || (a == 192 && b == 168)
                || (a == 172 && b >= 16 && b <= 31) || (a == 100 && b >= 64 && b <= 127);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }
}
