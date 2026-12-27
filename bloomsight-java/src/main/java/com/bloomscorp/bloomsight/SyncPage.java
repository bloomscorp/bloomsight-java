package com.bloomscorp.bloomsight;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * A page of submissions from {@link Bloomsight#getUnsynced()} (oldest first, up to 100) or
 * {@link Bloomsight#syncAll(String, String)} (newest first, up to 1,000).
 */
public final class SyncPage {

	private final List<Submission> items;
	private final String next;
	private final boolean hasMore;
	private final Instant nextAllowedAt;

	SyncPage(Map<String, Object> m) {
		List<Submission> list = new ArrayList<>();
		if (m.get("items") instanceof List) for (Object row : (List<?>) m.get("items")) list.add(new Submission(Fields.map(row)));
		this.items = Collections.unmodifiableList(list);
		this.next = Fields.str(m, "next");
		this.hasMore = Fields.bool(m, "hasMore");
		this.nextAllowedAt = Fields.instant(m, "nextAllowedAt");
	}

	public List<Submission> getItems() { return items; }

	/**
	 * Full sync only: pass as {@code before} in the next {@code syncAll} call;
	 * {@code null} when there is nothing older.
	 */
	public String getNext() { return next; }
	public boolean hasMore() { return hasMore; }

	/** The earliest the same call is allowed again (5 minutes for unsynced, 12 hours for full sync). */
	public Instant getNextAllowedAt() { return nextAllowedAt; }
}
