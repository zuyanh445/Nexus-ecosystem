package io.github.zuyanh445.nexus.combat.io;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Bounded UTF-8 file reader for untrusted combat profile files. */
public final class BoundedFiles {

    private static final int BUFFER_SIZE = 8192;

    private BoundedFiles() {
    }

    /** Reads a UTF-8 file up to {@code maxBytes}, rejects malformed input and removes one BOM. */
    public static String readUtf8(Path file, int maxBytes) throws IOException {
        Objects.requireNonNull(file, "file");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        String label = file.getFileName().toString();
        byte[] bytes;
        try (InputStream input = Files.newInputStream(file)) {
            bytes = readBytes(input, maxBytes, label);
        }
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

    private static byte[] readBytes(InputStream input, int maxBytes, String label) throws IOException {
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
}
