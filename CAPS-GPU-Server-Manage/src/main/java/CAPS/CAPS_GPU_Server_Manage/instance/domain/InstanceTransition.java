package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.FAILED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.LOST;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.PROVISIONING;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.REJECTED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.REQUESTED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.RUNNING;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.STOPPED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.STOPPING;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;

/**
 * 인스턴스의 상태 전이 하나. 어느 상태로 바뀌는지와 전이할 때 함께 기록할 값을 담는다.
 * 현재 상태에서 전이할 수 있는지도 여기서 판정한다.
 * 사용자 요청, 스케줄 작업, Runner 보고가 모두 이 객체를 만들어 InstanceService.transit에 전달한다.
 */
public record InstanceTransition(InstanceStatus to, EndReason endReason, String endMessage, Instant occurredAt,
		Placement placement, String accessInfo) {

	/** 허용되는 전이. 여기에 없는 조합은 허용되지 않고, 끝난 상태에서는 다른 상태로 바뀌지 않는다 */
	private static final Map<InstanceStatus, Set<InstanceStatus>> ALLOWED = Map.of(
			REQUESTED, EnumSet.of(PROVISIONING, REJECTED, FAILED, STOPPING),
			PROVISIONING, EnumSet.of(RUNNING, FAILED, STOPPING),
			RUNNING, EnumSet.of(STOPPING, STOPPED, LOST),
			STOPPING, EnumSet.of(STOPPED, LOST));

	/**
	 * 배치 결과: 배치된 카드, 메모리 제한값(가용 크기 + 카드 모델의 손실), 배치된 자리의 연산 상한(제한을 끈 티어면 null),
	 * 역방향 터널 포트, JupyterLab의 터널 포트(노트북이 없으면 null)
	 */
	public record Placement(Gpu gpu, int vramLimitMib, Integer computeLimitPct, Integer tunnelPort, Integer notebookTunnelPort,
			java.util.List<Gpu> extraGpus) {

		public Placement {
			Objects.requireNonNull(gpu, "gpu");
			extraGpus = extraGpus == null ? java.util.List.of() : java.util.List.copyOf(extraGpus);
		}

		/** 카드 한 장의 배치 */
		public Placement(Gpu gpu, int vramLimitMib, Integer computeLimitPct, Integer tunnelPort, Integer notebookTunnelPort) {
			this(gpu, vramLimitMib, computeLimitPct, tunnelPort, notebookTunnelPort, null);
		}

		/** 노트북이 없는 배치 */
		public Placement(Gpu gpu, int vramLimitMib, Integer computeLimitPct, Integer tunnelPort) {
			this(gpu, vramLimitMib, computeLimitPct, tunnelPort, null);
		}

		/** 터널 포트가 없는 배치(작업 실행처럼 접속이 없는 경우와 테스트) */
		public Placement(Gpu gpu, int vramLimitMib, Integer computeLimitPct) {
			this(gpu, vramLimitMib, computeLimitPct, null);
		}
	}

	public InstanceTransition {
		Objects.requireNonNull(to, "to");
		if (to == REQUESTED) {
			throw new IllegalArgumentException("REQUESTED는 생성할 때만 지정되는 상태다");
		}
		if (to == STOPPING ? endReason == null || !endReason.isStopRequest()
				: endReason != null && endReason.endStatus() != to) {
			throw new IllegalArgumentException(to + "에 맞지 않는 종료 사유: " + endReason);
		}
		if ((to == REJECTED || to == FAILED || to == LOST) && endReason == null) {
			throw new IllegalArgumentException(to + "에는 종료 사유가 있어야 한다");
		}
		if (to == PROVISIONING && placement == null) {
			throw new IllegalArgumentException("PROVISIONING에는 배치 결과가 있어야 한다");
		}
		if (to != PROVISIONING && to != STOPPING && occurredAt == null) {
			throw new IllegalArgumentException(to + "에는 발생 시각이 있어야 한다");
		}
	}

	/** Runner가 배치할 카드를 정했다. 배치 결과를 기록한다. */
	public static InstanceTransition provisioning(Placement placement) {
		return new InstanceTransition(PROVISIONING, null, null, null, placement, null);
	}

	/** 컨테이너가 시작됐다. 접속 정보와 시작 시각(과금 시작)을 기록한다. */
	public static InstanceTransition running(String accessInfo, Instant startedAt) {
		return new InstanceTransition(RUNNING, null, null, startedAt, null, accessInfo);
	}

	/** 종료를 요청한다. 사유는 USER_STOP이나 ADMIN_STOP이고, 강제 종료면 관리자가 입력한 사유 내용을 함께 기록한다. */
	public static InstanceTransition stopping(EndReason reason, String message) {
		return new InstanceTransition(STOPPING, reason, message, null, null, null);
	}

	/**
	 * 종료됨. 종료를 요청해 둔 인스턴스(STOPPING)가 종료된 것이면 요청할 때 기록한 사유(end_reason)와 내용(end_message)이 그대로 남고 reason은 사용하지 않는다. message는 기록해 둔 내용이 없을 때만 기록한다.
	 * 실행 중(RUNNING)에서 곧바로 종료된 것이면 비정상 종료 사유(HOST_OOM, KILLED, VRAM_OVERUSE, DISK_OVERUSE)를 지정한다.
	 */
	public static InstanceTransition stopped(EndReason reason, String message, Instant endedAt) {
		return new InstanceTransition(STOPPED, reason, message, endedAt, null, null);
	}

	/** 자리가 없어 거절됨 */
	public static InstanceTransition rejected(String message, Instant endedAt) {
		return new InstanceTransition(REJECTED, EndReason.NO_CAPACITY, message, endedAt, null, null);
	}

	/** 시작 실패. 사유는 INIT_FAILED나 RUNNER_TIMEOUT이다. */
	public static InstanceTransition failed(EndReason reason, String message, Instant endedAt) {
		return new InstanceTransition(FAILED, reason, message, endedAt, null, null);
	}

	/** 상실됨. 장비가 재부팅되거나 꺼지거나 회수되어 인스턴스가 없어졌다 */
	public static InstanceTransition lost(String message, Instant endedAt) {
		return new InstanceTransition(LOST, EndReason.NODE_LOST, message, endedAt, null, null);
	}

	/** from에서 to로 가는 전이가 허용되는가 */
	public static boolean allowed(InstanceStatus from, InstanceStatus to) {
		return ALLOWED.getOrDefault(from, Set.of()).contains(to);
	}

	/** 현재 상태에서 이 전이가 허용되는가. 허용되는 조합이어야 하고, 사유에 따라 조건이 더 붙는 전이가 둘 있다. */
	public boolean allowedFrom(InstanceStatus from) {
		if (!allowed(from, to)) {
			return false;
		}
		if (from == RUNNING && to == STOPPED) {
			// 실행 중(RUNNING)에서 곧바로 종료됨(STOPPED)으로 바뀌는 것은 비정상 종료뿐이다. 사용자나 관리자의 종료는 STOPPING을 거친다
			return endReason != null && !endReason.isStopRequest();
		}
		if (endReason == EndReason.RUNNER_TIMEOUT) {
			// 무응답은 Runner가 가져가기 전의 요청에만 해당한다. 그사이 배치 보고가 왔으면 건드리지 않는다
			return from == REQUESTED;
		}
		return true;
	}
}
