package com.bloomscorp.bloomsight;

import com.bloomscorp.bloomsight.FakeBlooms.Answer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Forwarding and sync (blooms.ai forwarding.md), the same cases as bloomsight-node's. */
class SyncTest {

	static final String KEY = "blm_live_" + "c".repeat(64);
	FakeBlooms fake;
	final List<Long> waits = Collections.synchronizedList(new ArrayList<>());

	@BeforeEach
	void start() throws Exception { fake = new FakeBlooms(); waits.clear(); }

	@AfterEach
	void stop() { fake.close(); }

	Bloomsight client() {
		Bloomsight c = Bloomsight.builder().apiKey(KEY).baseUrl(fake.baseUrl()).build();
		c.setSleeper(waits::add);
		return c;
	}

	static Map<String, Object> map(Object... pairs) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
		return m;
	}

	static Answer page(Object items, Object next, boolean hasMore) {
		return Answer.sent(map("items", items, "next", next, "hasMore", hasMore, "nextAllowedAt", "2026-12-28T00:00:00.000Z"));
	}

	static Answer tooSoon(int seconds) {
		return Answer.json(429, map("success", false, "code", "SYNC_TOO_SOON", "message", "Too soon", "nextAllowedAt", "2026-12-28T00:00:00.000Z"),
			"Retry-After", String.valueOf(seconds));
	}

	@Test
	void unsyncedReadsPendingWithTemplate() {
		fake.answer(page(List.of(map("id", "a", "type", "bloomsight.email.submission", "reason", "FAILED", "template", map("id", "t", "name", "Contact"), "data", map("name", "Asha"))), null, false));
		SyncPage p = client().getUnsynced("t1");
		assertEquals("GET", fake.seen.get(0).method);
		assertEquals("/api/v1/bloomsight/email/sync/pending?templateId=t1", fake.seen.get(0).path);
		assertEquals("FAILED", p.getItems().get(0).getReason());
		assertEquals("Asha", p.getItems().get(0).getData().get("name"));
		assertEquals(Instant.parse("2026-12-28T00:00:00Z"), p.getNextAllowedAt());
	}

	@Test
	void tooSoonIsThrownAtOnceAndNotRetried() {
		fake.answer(tooSoon(20));
		BloomsightException e = assertThrows(BloomsightException.class, () -> client().getUnsynced());
		assertEquals("SYNC_TOO_SOON", e.getCode());
		assertEquals(20L, e.getRetryAfter());
		assertEquals("2026-12-28T00:00:00.000Z", e.getDetails().get("nextAllowedAt"));
		assertEquals(1, fake.seen.size());
		assertTrue(waits.isEmpty());
		fake.answer(tooSoon(5));
		assertThrows(BloomsightException.class, () -> client().syncAll(null, null));
		assertTrue(waits.isEmpty());
	}

	@Test
	void confirmPostsIdsAndChecksTheirNumber() {
		fake.answer(Answer.sent(map("confirmed", 2, "ignored", 0)));
		assertEquals(2, client().confirmSynced(Arrays.asList("a", "b")));
		assertEquals("POST", fake.seen.get(0).method);
		assertEquals("/api/v1/bloomsight/email/sync/confirm", fake.seen.get(0).path);
		assertEquals(map("ids", Arrays.asList("a", "b")), fake.seen.get(0).body);
		assertEquals("INVALID_IDS", assertThrows(BloomsightException.class, () -> client().confirmSynced(Collections.emptyList())).getCode());
		List<String> many = new ArrayList<>();
		for (int i = 0; i < 101; i++) many.add(String.valueOf(i));
		assertThrows(BloomsightException.class, () -> client().confirmSynced(many));
		assertEquals(1, fake.seen.size());
	}

	@Test
	void syncAllPassesBeforeAndReturnsNext() {
		fake.answer(page(List.of(), "n2", true));
		SyncPage p = client().syncAll("t", "n1");
		assertEquals("/api/v1/bloomsight/email/sync/all?templateId=t&before=n1", fake.seen.get(0).path);
		assertEquals("n2", p.getNext());
		assertTrue(p.hasMore());
		fake.answer(page(List.of(), null, false));
		assertNull(client().syncAll(null, null).getNext());
		assertEquals("/api/v1/bloomsight/email/sync/all", fake.seen.get(1).path);
	}

	// ── verify ──
	static final String SECRET = "whsec_" + "d".repeat(48);
	static final String BODY = "{\"id\":\"s1\",\"type\":\"bloomsight.email.submission\",\"createdAt\":\"2026-12-27T10:00:00.000Z\",\"projectId\":\"p\",\"template\":{\"id\":\"t\",\"name\":\"Contact\"},\"data\":{\"name\":\"Asha\"}}";
	static final Instant NOW = Instant.parse("2026-12-27T10:00:00Z");

	static String sign(String secret, String body, long t) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		StringBuilder hex = new StringBuilder();
		for (byte b : mac.doFinal((t + "." + body).getBytes(StandardCharsets.UTF_8))) hex.append(String.format("%02x", b));
		return "t=" + t + ",v1=" + hex;
	}

	@Test
	void genuineRequestReturnsTheSubmission() throws Exception {
		Submission s = BloomsightForwarding.verify(SECRET, BODY.getBytes(StandardCharsets.UTF_8), sign(SECRET, BODY, NOW.getEpochSecond()), Duration.ofMinutes(5), NOW);
		assertEquals("s1", s.getId());
		assertEquals("Contact", s.getTemplateName());
		assertEquals("Asha", s.getData().get("name"));
	}

	@Test
	void wrongSecretChangedBodyOrNoHeaderIsRefused() throws Exception {
		long t = NOW.getEpochSecond();
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		assertEquals("INVALID_SIGNATURE", assertThrows(BloomsightException.class, () -> BloomsightForwarding.verify(SECRET, body, sign("whsec_" + "e".repeat(48), BODY, t), Duration.ofMinutes(5), NOW)).getCode());
		byte[] changed = BODY.replace("Asha", "Eve").getBytes(StandardCharsets.UTF_8);
		assertEquals("INVALID_SIGNATURE", assertThrows(BloomsightException.class, () -> BloomsightForwarding.verify(SECRET, changed, sign(SECRET, BODY, t), Duration.ofMinutes(5), NOW)).getCode());
		assertEquals("INVALID_SIGNATURE", assertThrows(BloomsightException.class, () -> BloomsightForwarding.verify(SECRET, body, null, Duration.ofMinutes(5), NOW)).getCode());
	}

	@Test
	void oldSignatureOrOtherBodyIsRefused() throws Exception {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		String old = sign(SECRET, BODY, NOW.getEpochSecond() - 600);
		assertEquals("STALE_SIGNATURE", assertThrows(BloomsightException.class, () -> BloomsightForwarding.verify(SECRET, body, old, Duration.ofMinutes(5), NOW)).getCode());
		String other = "{\"hello\":\"world\"}";
		String signed = sign(SECRET, other, NOW.getEpochSecond());
		assertEquals("BAD_BODY", assertThrows(BloomsightException.class, () -> BloomsightForwarding.verify(SECRET, other.getBytes(StandardCharsets.UTF_8), signed, Duration.ofMinutes(5), NOW)).getCode());
	}
}
