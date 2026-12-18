package io.github.zuyanh445.nexus.core.io;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Bounded input helpers for untrusted configuration and metadata files. */
public final class BoundedIo {

    private static final int BUFFER_SIZE = 8192;

    private BoundedIo() {
    }

    /** Reads at most {@code maxBytes} bytes and fails if the stream has more. */
    public static byte[] readBytes(InputStream input, int maxBytes, String label) throws IOException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(label, "label");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[BUFFER_SIZE];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException(label + ": input exceeds the limit of " + maxBytes + " bytes");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    /** Reads bounded UTF-8 with malformed input rejected and removes one leading BOM. */
    public static String readUtf8(InputStream input, int maxBytes, String label) throws IOException {
        byte[] bytes = readBytes(input, maxBytes, label);
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
                return text.substring(1);
            }
            return text;
        } catch (CharacterCodingException error) {
            throw new IOException(label + ": input is not valid UTF-8", error);
        }
    }
}
