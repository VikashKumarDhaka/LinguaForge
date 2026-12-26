package dev.phrasecraft.english;

import java.net.URI;
import java.net.URISyntaxException;

final class MatchLinks {
    static final String UUID_PATTERN = "[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}";
    private static final String ROOM_PATH = "/vpaas-magic-cookie-[a-f0-9]{32}/linguaforge-" + UUID_PATTERN;

    private MatchLinks() {}

    static String call(String raw, String match) {
        if (raw == null || raw.length() > 4096 || !match.matches(UUID_PATTERN)) return "";
        try {
            URI uri = new URI(raw);
            String query = uri.getRawQuery();
            if (!"https".equals(uri.getScheme()) || !"8x8.vc".equals(uri.getHost())
                    || uri.getRawUserInfo() != null || uri.getPort() != -1 || uri.getRawFragment() != null
                    || !uri.getRawPath().matches(ROOM_PATH) || !uri.getRawPath().endsWith("/linguaforge-" + match) || query == null
                    || !query.matches("jwt=[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")) {
                return "";
            }
            return raw + "#config.startWithAudioMuted=true&config.startWithVideoMuted=true";
        } catch (URISyntaxException e) {
            return "";
        }
    }
}
