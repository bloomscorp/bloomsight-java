package com.bloomscorp.bloomsight;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Checks a request Bloomsight forwarded to your server (blooms.ai forwarding.md §4.2).
 *
 * <pre>{@code
 * @PostMapping(value = "/bloomsight", consumes = "application/json")
 * ResponseEntity<Void> forwarded(@RequestBody byte[] body, @RequestHeader("Blooms-Signature") String signature) {
 *     Submission s = BloomsightForwarding.verify(secret, body, signature);
 *     store.saveOnce(s.getId(), s);   // the same id can arrive twice
 *     return ResponseEntity.noContent().build();
 * }
 * }</pre>
 *
 * Pass the body exactly as it arrived. Throws {@link BloomsightException} with code
 * {@code INVALID_SIGNATURE}, {@code STALE_SIGNATURE} (more than 5 minutes from now)
 * or {@code BAD_BODY}.
 */
public final class BloomsightForwarding {

	private static final Duration TOLERANCE = Duration.ofMinutes(5);

	private BloomsightForwarding() {
	}

	public static Submission verify(String secret, byte[] rawBody, String signatureHeader) {
		return verify(secret, rawBody, signatureHeader, TOLERANCE, Instant.now());
	}

	public static Submission verify(String secret, String rawBody, String signatureHeader) {
		return verify(secret, rawBody == null ? new byte[0] : rawBody.getBytes(StandardCharsets.UTF_8), signatureHeader, TOLERANCE, Instant.now());
	}

	public static Submission verify(String secret, byte[] rawBody, String signatureHeader, Duration tolerance, Instant now) {
		Map<String, String> parts = new HashMap<>();
		for (String p : String.valueOf(signatureHeader).split(",")) {
			int eq = p.indexOf('=');
			if (eq > 0) parts.put(p.substring(0, eq).trim(), p.substring(eq + 1).trim());
		}
		long t;
		try {
			t = Long.parseLong(parts.getOrDefault("t", ""));
		} catch (NumberFormatException e) {
			throw new BloomsightException("INVALID_SIGNATURE", "The Blooms-Signature header is missing or malformed");
		}
		String v1 = parts.get("v1");
		if (secret == null || secret.isEmpty() || v1 == null || !v1.matches("^[0-9a-f]{64}$")) {
			throw new BloomsightException("INVALID_SIGNATURE", "The Blooms-Signature header is missing or malformed");
		}
		byte[] body = rawBody == null ? new byte[0] : rawBody;
		byte[] want = hmac(secret, (t + ".").getBytes(StandardCharsets.UTF_8), body);
		if (!MessageDigest.isEqual(want, hex(v1))) {
			throw new BloomsightException("INVALID_SIGNATURE",
				"The signature does not match: wrong secret, or the body was changed (pass the raw body)");
		}
		if (Math.abs(now.getEpochSecond() - t) > tolerance.getSeconds()) {
			throw new BloomsightException("STALE_SIGNATURE", "Signed too far from now; check your server's clock");
		}
		Object parsed;
		try {
			parsed = Json.parse(new String(body, StandardCharsets.UTF_8));
		} catch (IllegalArgumentException e) {
			throw new BloomsightException("BAD_BODY", "The body is not JSON");
		}
		if (!(parsed instanceof Map) || !"bloomsight.email.submission".equals(((Map<?, ?>) parsed).get("type"))
			|| !(((Map<?, ?>) parsed).get("id") instanceof String)) {
			throw new BloomsightException("BAD_BODY", "The body is not a Bloomsight submission");
		}
		return new Submission(Fields.map(parsed));
	}

	private static byte[] hmac(String secret, byte[] prefix, byte[] body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			mac.update(prefix);
			return mac.doFinal(body);
		} catch (NoSuchAlgorithmException | InvalidKeyException e) {
			throw new IllegalStateException("HmacSHA256 is not available", e);
		}
	}

	private static byte[] hex(String s) {
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		return out;
	}
}
