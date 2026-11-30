package CAPS.CAPS_GPU_Server_Manage.outage.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 백엔드 실행 한 번. 시작할 때 만들고 aliveAt을 주기적으로 갱신하며, 정상 종료하면 stoppedAt을 남긴다.
 * 이전 실행의 끝(stoppedAt, 없으면 aliveAt)과 이번 시작 사이에 웹사이트와 로그인이 멈춰 있었다.
 */
@Entity
@Table(name = "service_run")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ServiceRun {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "alive_at", nullable = false)
	private Instant aliveAt;

	@Column(name = "stopped_at")
	private Instant stoppedAt;

	@Column(name = "acknowledged_at")
	private Instant acknowledgedAt;

	@Column(name = "acknowledged_by")
	private Long acknowledgedBy;

	public static ServiceRun start(Instant now) {
		ServiceRun run = new ServiceRun();
		run.startedAt = now;
		run.aliveAt = now;
		return run;
	}

	/** 이 실행이 끝난 시각: 정상 종료했으면 그 시각, 아니면 마지막으로 살아 있던 시각 */
	public Instant lastSeen() {
		return stoppedAt != null ? stoppedAt : aliveAt;
	}

	public void acknowledge(Long adminId, Instant now) {
		if (acknowledgedAt == null) {
			acknowledgedAt = now;
			acknowledgedBy = adminId;
		}
	}
}
