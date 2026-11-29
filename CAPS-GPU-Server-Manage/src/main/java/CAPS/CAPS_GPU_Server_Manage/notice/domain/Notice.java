package CAPS.CAPS_GPU_Server_Manage.notice.domain;

import java.time.Duration;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 관리자가 쓰는 장애, 점검, 안내 공지 */
@Entity
@Table(name = "notice")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notice {

	/** 점검은 시작 며칠 전부터 미리 알린다 */
	public static final Duration MAINTENANCE_AHEAD = Duration.ofDays(7);
	/** 해결한 장애를 '해결됨'으로 남겨 두는 시간 */
	public static final Duration RESOLVED_KEPT = Duration.ofHours(12);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private NoticeKind kind;

	@Column(nullable = false, length = 120)
	private String title;

	@Column(length = 2000)
	private String body;

	/** 영어 제목과 내용(선택). 영어 화면에 보인다 */
	@Column(name = "title_en", length = 120)
	private String titleEn;

	@Column(name = "body_en", length = 2000)
	private String bodyEn;

	@Column(name = "starts_at", nullable = false)
	private Instant startsAt;

	@Column(name = "ends_at")
	private Instant endsAt;

	@Column(name = "resolved_at")
	private Instant resolvedAt;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "created_by", updatable = false)
	private User createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static Notice create(NoticeKind kind, String title, String body, Instant startsAt, Instant endsAt, User by,
			Instant now) {
		Notice n = new Notice();
		n.kind = kind;
		n.createdBy = by;
		n.createdAt = now;
		n.update(title, body, startsAt, endsAt, now);
		return n;
	}

	public void update(String title, String body, Instant startsAt, Instant endsAt, Instant now) {
		this.title = title;
		this.body = body;
		this.startsAt = startsAt;
		this.endsAt = endsAt;
		this.updatedAt = now;
	}

	/** 영어 제목과 내용을 바꾼다(null이면 없앰) */
	public void changeEnglish(String titleEn, String bodyEn, Instant now) {
		this.titleEn = titleEn;
		this.bodyEn = bodyEn;
		this.updatedAt = now;
	}

	/** 장애를 해결로 표시한다. 다시 부르면 해결을 취소한다 */
	public void resolve(boolean resolved, Instant now) {
		this.resolvedAt = resolved ? now : null;
		this.updatedAt = now;
	}

	/** 사용자에게 지금 보이는가 */
	public boolean visibleAt(Instant now) {
		return switch (kind) {
			case INCIDENT -> !startsAt.isAfter(now) && (resolvedAt == null || resolvedAt.plus(RESOLVED_KEPT).isAfter(now));
			case MAINTENANCE -> !startsAt.minus(MAINTENANCE_AHEAD).isAfter(now) && endsAt.isAfter(now);
			case INFO -> !startsAt.isAfter(now) && (endsAt == null || endsAt.isAfter(now));
		};
	}

	/** 지금의 단계: 장애는 진행 중/해결됨, 점검은 예정/진행 중, 안내는 게시 중 */
	public NoticeStage stageAt(Instant now) {
		return switch (kind) {
			case INCIDENT -> resolvedAt == null ? NoticeStage.ONGOING : NoticeStage.RESOLVED;
			case MAINTENANCE -> startsAt.isAfter(now) ? NoticeStage.SCHEDULED : NoticeStage.ONGOING;
			case INFO -> NoticeStage.ONGOING;
		};
	}
}
