package com.bloomscorp.bloomsight;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;

/**
 * One form submission, as forwarded to your server and as returned by the sync calls
 * (blooms.ai documentation/bloomsight/forwarding.md §3). Store it by {@link #getId()}:
 * the same submission can arrive twice.
 */
public final class Submission {

	private final String id;
	private final Instant createdAt;
	private final String projectId;
	private final String templateId;
	private final String templateName;
	private final Map<String, Object> data;
	private final String page;
	private final String country;
	private final String source;
	private final String reason;
	private final Instant failedAt;

	Submission(Map<String, Object> m) {
		this.id = Fields.str(m, "id");
		this.createdAt = Fields.instant(m, "createdAt");
		this.projectId = Fields.str(m, "projectId");
		Map<String, Object> t = m.get("template") instanceof Map ? Fields.map(m.get("template")) : Collections.emptyMap();
		this.templateId = Fields.str(t, "id");
		this.templateName = Fields.str(t, "name");
		this.data = m.get("data") instanceof Map ? Collections.unmodifiableMap(Fields.map(m.get("data"))) : null;
		this.page = Fields.str(m, "page");
		this.country = Fields.str(m, "country");
		this.source = Fields.str(m, "source");
		this.reason = Fields.str(m, "reason");
		this.failedAt = Fields.instant(m, "failedAt");
	}

	public String getId() { return id; }
	public Instant getCreatedAt() { return createdAt; }
	public String getProjectId() { return projectId; }
	public String getTemplateId() { return templateId; }
	public String getTemplateName() { return templateName; }

	/** The values the visitor submitted; {@code null} only for a submission removed by retention. */
	public Map<String, Object> getData() { return data; }

	/** The page it was sent from, when known. */
	public String getPage() { return page; }
	public String getCountry() { return country; }

	/** {@code sdk} (a website form) or {@code api} (a backend). */
	public String getSource() { return source; }

	/**
	 * Only from {@link Bloomsight#getUnsynced()}: why it was not forwarded. {@code FAILED},
	 * {@code NO_APPROVED_ADDRESS}, {@code BACKLOG_FULL}, {@code FORWARDING_OFF},
	 * {@code ADDRESS_REVOKED} or {@code REMOVED}.
	 */
	public String getReason() { return reason; }
	public Instant getFailedAt() { return failedAt; }

	@Override
	public String toString() {
		return "Submission[" + id + ", " + templateName + "]";
	}
}
