package CAPS.CAPS_GPU_Server_Manage.event.domain;

import java.time.Instant;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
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

/**
 * 이벤트 한 건. 관리자의 이벤트 피드와 사용자의 알림을 한 테이블이 겸한다(ERD 3.13).
 * 대상 사용자(user)가 있는 행은 그 사용자의 알림이다. 읽음 여부는 행마다 저장하지 않고 users.notifications_read_at 하나로 판별한다.
 * 행은 수정하거나 삭제하지 않는다. 장비나 계정이 삭제되면 이를 참조하는 컬럼만 비워진다(DB의 ON DELETE SET NULL).
 */
@Entity
@Table(name = "event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Event {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 40)
	private EventType type;

	/** 종류에 따라 정해진다. 필터링하기 쉽게 함께 저장해 둔다 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 10)
	private Severity severity;

	/** 관련 장비. 인스턴스의 이벤트면 인스턴스가 배치된 장비다(배치 전이면 없다) */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "node_id", updatable = false)
	private Node node;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "instance_id", updatable = false)
	private Instance instance;

	/** 알림을 받는 사용자. 사용자 알림이 아닌 종류에는 없다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id", updatable = false)
	private User user;

	/** 화면에 그대로 표시되는 문장. 문구는 EventMessages에 있다 */
	@Column(nullable = false, updatable = false, length = 300)
	private String message;

	/** 관리자가 보는 상세 정보(JSON 문자열). Runner가 보낸 메시지 같은 것이 여기에 들어간다 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(updatable = false)
	private String payload;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/**
	 * 이벤트 한 건을 만든다. 심각도는 종류에 따라 정해진다.
	 * 사용자 알림인 종류에는 대상 사용자가 있어야 하고, 아닌 종류에는 사용자를 지정하지 않는다.
	 */
	public static Event of(EventType type, Node node, Instance instance, User user, String message, String payload,
			Instant createdAt) {
		if (type.isUserNotification() != (user != null)) {
			throw new IllegalArgumentException(type + "의 대상 사용자가 맞지 않는다");
		}
		Event event = new Event();
		event.type = type;
		event.severity = type.severity();
		event.node = node;
		event.instance = instance;
		event.user = user;
		event.message = Objects.requireNonNull(message, "message");
		event.payload = payload;
		event.createdAt = Objects.requireNonNull(createdAt, "createdAt");
		return event;
	}
}
