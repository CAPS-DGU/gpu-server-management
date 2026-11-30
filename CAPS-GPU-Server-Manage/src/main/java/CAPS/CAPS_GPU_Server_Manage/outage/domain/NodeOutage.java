package CAPS.CAPS_GPU_Server_Manage.outage.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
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
 * 장비 하나의 보고 끊김. startedAt은 끊기기 전 마지막 보고 시각, endedAt은 다시 온 첫 보고 시각이다(끊긴 동안은 null).
 * 끊김이 시작될 때 그 장비에 있던 활성 인스턴스를 함께 기록한다.
 */
@Entity
@Table(name = "node_outage")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NodeOutage {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "node_id", nullable = false)
	private Node node;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "detected_at", nullable = false)
	private Instant detectedAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private OutageCause cause;

	/** 끊기기 전에 장비가 알려 준 runner 시작 시각과 서버 부팅 시각 */
	@Column(name = "runner_started_before")
	private Instant runnerStartedBefore;

	@Column(name = "booted_before")
	private Instant bootedBefore;

	@Column(name = "acknowledged_at")
	private Instant acknowledgedAt;

	@Column(name = "acknowledged_by")
	private Long acknowledgedBy;

	@ElementCollection
	@CollectionTable(name = "node_outage_instance", joinColumns = @JoinColumn(name = "outage_id"))
	@Column(name = "instance_id")
	private Set<Long> instanceIds = new LinkedHashSet<>();

	public static NodeOutage open(Node node, Instant startedAt, Instant detectedAt, Set<Long> instanceIds) {
		NodeOutage outage = new NodeOutage();
		outage.node = node;
		outage.startedAt = startedAt;
		outage.detectedAt = detectedAt;
		outage.runnerStartedBefore = node.getRunnerStartedAt();
		outage.bootedBefore = node.getBootedAt();
		outage.instanceIds.addAll(instanceIds);
		return outage;
	}

	public void close(Instant endedAt, OutageCause cause) {
		this.endedAt = endedAt.isBefore(startedAt) ? startedAt : endedAt;
		this.cause = cause;
	}

	public boolean isOngoing() {
		return endedAt == null;
	}

	public void acknowledge(Long adminId, Instant now) {
		if (acknowledgedAt == null) {
			acknowledgedAt = now;
			acknowledgedBy = adminId;
		}
	}

	/** 끊긴 시간. 진행 중이면 지금까지 */
	public Duration duration(Instant now) {
		return Duration.between(startedAt, endedAt == null ? now : endedAt);
	}

	/** 과금을 멈추는 끊김인지. 진행 중인 끊김은 원인을 모르므로 멈춘다(다시 연결될 때 원인이 정해진다) */
	public boolean pausesCharging() {
		return cause == null || cause.serverUnusable();
	}

	/** [from, to)와 겹치는 초. 진행 중이면 to까지로 본다 */
	public long overlapSeconds(Instant from, Instant to) {
		Instant end = endedAt == null || endedAt.isAfter(to) ? to : endedAt;
		Instant start = startedAt.isBefore(from) ? from : startedAt;
		return Math.max(Duration.between(start, end).getSeconds(), 0);
	}
}
