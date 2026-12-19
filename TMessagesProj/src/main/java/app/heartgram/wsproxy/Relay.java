package app.heartgram.wsproxy;

import java.net.URI;

record Relay(String host, int port, String path) {
    static Relay parse(String value, int dc, boolean media) {
        if (value.isEmpty() || value.length()>512) return null;
        String kws = "kws" + dc + (media ? "-1" : "");
        if (value.startsWith("*.")) value = "{kws}." + value.substring(2);
        if (!value.contains("://")) {
            if (!value.contains("/") && !value.contains("{") && !value.endsWith(".workers.dev")) value = "{kws}." + value;
            value = "wss://" + value;
        }
        try {
            URI uri = URI.create(value.replace("{kws}", kws).replace("{dc}",String.valueOf(dc)));
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"wss".equalsIgnoreCase(uri.getScheme())) return null;
            String host = uri.getHost();
            if (host==null || !host.contains(".") || host.matches("[0-9.]+") || uri.getRawUserInfo()!=null || uri.getFragment()!=null) return null;
            int port = uri.getPort()==-1 ? 443 : uri.getPort();
            if (port<1 || port>65535) return null;
            String path = uri.getRawPath();
            if (path.isEmpty() || path.equals("/")) path = "/apiws";
            if (uri.getRawQuery()!=null) path += "?" + uri.getRawQuery();
            return new Relay(host,port,path);
        } catch (IllegalArgumentException ex) { return null; }
    }
}
