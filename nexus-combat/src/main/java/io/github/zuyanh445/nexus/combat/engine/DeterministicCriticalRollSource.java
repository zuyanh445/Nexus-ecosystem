package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Deterministic critical roll derived from the immutable request.
 *
 * <p>The canonical UTF-8 key is the pipe-separated sequence:
 * {@code requestId, targetId, sourceActorId-or-dash, sourceEntityId-or-dash,
 * sourceModule-or-dash, damageTypeId, baseAmountBitsHex, profileId,
 * mitigationMode, sorted context entries}. Each context entry is encoded as
 * {@code key=valueBitsHex}. The roll is the first 64 bits of
 * {@code SHA-256(key)} shifted right by 11 bits, divided by {@code 2^53}; it
 * is always in {@code [0, 1)}. The roll does not use a shared random source,
 * wall-clock time or process state, so identical requests produce identical
 * rolls on every thread and JVM.</p>
 */
final class DeterministicCriticalRollSource implements CriticalRollSource {

    private static final double SCALE = 0x1.0p-53;

    @Override
    public double roll(DamageRequest request) {
        String key = canonicalKey(request);
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is not available", error);
        }
        byte[] hash = digest.digest(key.getBytes(StandardCharsets.UTF_8));
        long first = ByteBuffer.wrap(hash, 0, Long.BYTES).getLong();
        return (first >>> 11) * SCALE;
    }

    static String canonicalKey(DamageRequest request) {
        StringBuilder key = new StringBuilder(256);
        key.append(request.requestId()).append('|');
        key.append(request.targetId()).append('|');
        appendUuid(key, request.sourceActorId());
        key.append('|');
        appendUuid(key, request.sourceEntityId());
        key.append('|');
        key.append(request.sourceModule() == null ? "-" : request.sourceModule()).append('|');
        key.append(request.damageType().id()).append('|');
        key.append(Long.toHexString(Double.doubleToLongBits(request.baseAmount()))).append('|');
        key.append(request.profileId()).append('|');
        key.append(request.mitigationMode().name()).append('|');
        Map<String, Double> sorted = new TreeMap<>(request.context());
        for (Map.Entry<String, Double> entry : sorted.entrySet()) {
            key.append(entry.getKey()).append('=')
                    .append(Long.toHexString(Double.doubleToLongBits(entry.getValue())))
                    .append(';');
        }
        return key.toString();
    }

    private static void appendUuid(StringBuilder key, UUID value) {
        key.append(value == null ? "-" : value.toString());
    }
}
