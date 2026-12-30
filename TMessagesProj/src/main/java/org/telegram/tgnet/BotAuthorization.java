package org.telegram.tgnet;

import java.util.Arrays;
import org.telegram.tlgen.TLGen_auth_Authorization;

/** auth.importBotAuthorization. A one-use request, never part of stored login state. */
public final class BotAuthorization extends TLMethod<TLGen_auth_Authorization> {
    private static final int CONSTRUCTOR = 0x67a3ff2c;
    private final int apiId;
    private final transient String apiHash;
    private final transient byte[] token;
    public final long botId;

    private BotAuthorization(int apiId, String apiHash, long botId, byte[] token) {
        this.apiId = apiId;
        this.apiHash = apiHash;
        this.botId = botId;
        this.token = token;
    }

    /** Parse directly from the masked editor without making an immutable token String. */
    public static BotAuthorization parse(CharSequence value, int apiId, String apiHash) {
        if (value == null || value.length() > 192 || apiId <= 0 || apiHash == null || apiHash.isEmpty()) return null;
        int start = 0, end = value.length();
        while (start < end && Character.isWhitespace(value.charAt(start))) start++;
        while (end > start && Character.isWhitespace(value.charAt(end - 1))) end--;
        if (end == start || value.charAt(start) == '0') return null;
        long id = 0;
        int split = start;
        while (split < end && value.charAt(split) != ':') {
            int digit = value.charAt(split++) - '0';
            if (digit < 0 || digit > 9 || id > (Long.MAX_VALUE - digit) / 10) return null;
            id = id * 10 + digit;
        }
        int secretLength = end - split - 1;
        if (id == 0 || secretLength < 20 || secretLength > 128) return null;
        for (int i = split + 1; i < end; i++) {
            char c = value.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '_' || c == '-')) return null;
        }
        byte[] bytes = new byte[end - start];
        for (int i = start; i < end; i++) bytes[i - start] = (byte) value.charAt(i);
        return new BotAuthorization(apiId, apiHash, id, bytes);
    }

    @Override
    public void serializeToStream(OutputSerializedData stream) {
        stream.writeInt32(CONSTRUCTOR);
        stream.writeInt32(0);
        stream.writeInt32(apiId);
        stream.writeString(apiHash);
        // TL bytes and TL strings share framing. The input was checked to be ASCII.
        stream.writeByteArray(token);
    }

    @Override
    public TLGen_auth_Authorization deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
        return TLGen_auth_Authorization.TLdeserialize(stream, constructor, exception);
    }

    @Override
    public void freeResources() {
        Arrays.fill(token, (byte) 0);
    }

    @Override
    public String getName() {
        return "auth.importBotAuthorization";
    }

    @Override
    public String toString() {
        return "auth.importBotAuthorization";
    }
}
