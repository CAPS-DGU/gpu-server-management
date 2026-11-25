package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.FAILED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.LOST;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.PROVISIONING;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.REJECTED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.REQUESTED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.RUNNING;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.STOPPED;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.STOPPING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition.Placement;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/** 인스턴스의 상태 전이표와, 전이마다 함께 기록되는 값. */
class InstanceTransitionTest {

	private static final Instant T0 = Instant.parse("2026-11-17T05:00:13Z");
	private static final Gpu CARD = mock(Gpu.class);

	/** 기대하는 전이표: 현재 상태 → 전이할 수 있는 상태. 끝난 상태에서는 다른 상태로 바뀌지 않는다 */
	private static final Map<InstanceStatus, Set<InstanceStatus>> DOCUMENTED = Map.of(
			REQUESTED, EnumSet.of(PROVISIONING, REJECTED, FAILED, STOPPING),
			PROVISIONING, EnumSet.of(RUNNING, FAILED, STOPPING),
			RUNNING, EnumSet.of(STOPPING, STOPPED, LOST),
			STOPPING, EnumSet.of(STOPPED, LOST),
			STOPPED, EnumSet.noneOf(InstanceStatus.class),
			REJECTED, EnumSet.noneOf(InstanceStatus.class),
			FAILED, EnumSet.noneOf(InstanceStatus.class),
			LOST, EnumSet.noneOf(InstanceStatus.class));

	@Test
	@DisplayName("표에 있는 전이만 적용되고, 표에 없는 전이는 아무것도 바꾸지 않는다")
	void onlyDocumentedTransitionsApply() {
		for (InstanceStatus from : InstanceStatus.values()) {
			for (InstanceStatus to : InstanceStatus.values()) {
				boolean documented = DOCUMENTED.get(from).contains(to);
				assertThat(InstanceTransition.allowed(from, to)).as("%s → %s", from, to).isEqualTo(documented);
				if (to == REQUESTED) {
					// 접수 상태는 생성할 때만 지정된다. 접수 상태로 가는 전이는 만들 수 없다
					continue;
				}
				Instance instance = instanceIn(from);
				assertThat(instance.apply(to(to))).as("%s → %s", from, to).isEqualTo(documented);
				assertThat(instance.getStatus()).as("%s → %s", from, to).isEqualTo(documented ? to : from);
			}
		}
	}

	@Test
	@DisplayName("무응답 실패는 접수 상태에서만 적용되고, 실행 중 상태에서 곧바로 종료됨으로 바뀌는 것은 비정상 종료뿐이다")
	void reasonsNarrowTwoPaths() {
		InstanceTransition timeout = InstanceTransition.failed(EndReason.RUNNER_TIMEOUT, "무응답", T0);
		assertThat(timeout.allowedFrom(REQUESTED)).isTrue();
		// 그사이 배치 보고가 와서 준비 중이 됐으면 무응답으로 끝내지 않는다. 초기화 실패는 적용된다
		assertThat(timeout.allowedFrom(PROVISIONING)).isFalse();
		assertThat(InstanceTransition.failed(EndReason.INIT_FAILED, null, T0).allowedFrom(PROVISIONING)).isTrue();

		assertThat(InstanceTransition.stopped(EndReason.HOST_OOM, null, T0).allowedFrom(RUNNING)).isTrue();
		assertThat(InstanceTransition.stopped(EndReason.USER_STOP, null, T0).allowedFrom(RUNNING)).isFalse();
		assertThat(InstanceTransition.stopped(null, null, T0).allowedFrom(RUNNING)).isFalse();
		assertThat(InstanceTransition.stopped(null, null, T0).allowedFrom(STOPPING)).isTrue();
	}

	@Test
	@DisplayName("전이마다 함께 기록하는 값: 배치 결과, 시작 시각, 종료 사유와 끝난 시각. 요청해 둔 종료의 사유와 내용은 끝날 때 바뀌지 않는다")
	void writesWhatGoesWithEachTransition() {
		Instance instance = instanceIn(REQUESTED);
		assertThat(instance.getSshUsername()).isEqualTo("2020112028-llm");
		assertThat(instance.getUsableMib()).isEqualTo(1664);
		assertThat(instance.getCreditPerHour()).isEqualByComparingTo("50");

		instance.apply(InstanceTransition.provisioning(new Placement(CARD, 1920, 13)));
		assertThat(instance.getGpu()).isSameAs(CARD);
		assertThat(instance.getVramLimitMib()).isEqualTo(1920);
		assertThat(instance.getComputeLimitPct()).isEqualTo(13);

		instance.apply(InstanceTransition.running("{\"sshPort\":22013}", T0));
		assertThat(instance.getStartedAt()).isEqualTo(T0);
		assertThat(instance.getAccessInfo()).isEqualTo("{\"sshPort\":22013}");

		instance.apply(InstanceTransition.stopping(EndReason.ADMIN_STOP, "장시간 유휴"));
		assertThat(instance.getStatus()).isEqualTo(STOPPING);
		assertThat(instance.getEndReason()).isEqualTo(EndReason.ADMIN_STOP);
		assertThat(instance.getEndMessage()).isEqualTo("장시간 유휴");
		assertThat(instance.getEndedAt()).isNull();

		// 종료 중에 다시 온 종료 요청은 적용되지 않고, 먼저 기록한 사유가 그대로 남는다
		assertThat(instance.apply(InstanceTransition.stopping(EndReason.USER_STOP, null))).isFalse();
		assertThat(instance.getEndReason()).isEqualTo(EndReason.ADMIN_STOP);

		// 3시간 21분 7초 뒤에 종료됐다. 요율 50이면 167.60이다
		Instant endedAt = T0.plusSeconds(3 * 3600 + 21 * 60 + 7);
		assertThat(instance.accruedCredit(T0.plusSeconds(3600))).isEqualByComparingTo("50.00");
		instance.apply(InstanceTransition.stopped(EndReason.KILLED, null, endedAt));
		assertThat(instance.getStatus()).isEqualTo(STOPPED);
		assertThat(instance.getEndReason()).isEqualTo(EndReason.ADMIN_STOP);
		assertThat(instance.getEndMessage()).isEqualTo("장시간 유휴");
		assertThat(instance.getEndedAt()).isEqualTo(endedAt);
		assertThat(instance.accruedCredit(endedAt.plusSeconds(999))).isEqualTo(new BigDecimal("167.60"));

		// 요청해 둔 종료가 끝날 때 Runner가 메시지를 보내도 관리자가 입력한 사유는 바뀌지 않는다
		Instance forced = instanceIn(RUNNING);
		forced.apply(InstanceTransition.stopping(EndReason.ADMIN_STOP, "장시간 유휴"));
		forced.apply(InstanceTransition.stopped(EndReason.KILLED, "exit code 137", T0));
		assertThat(forced.getEndMessage()).isEqualTo("장시간 유휴");
		// 요청할 때 기록한 내용이 없으면 Runner의 메시지를 기록한다
		Instance byUser = instanceIn(STOPPING);
		byUser.apply(InstanceTransition.stopped(EndReason.KILLED, "exit code 0", T0));
		assertThat(byUser.getEndReason()).isEqualTo(EndReason.USER_STOP);
		assertThat(byUser.getEndMessage()).isEqualTo("exit code 0");
		// 종료 중에 상실되면 사유가 NODE_LOST로 바뀌고, 강제 종료 사유는 남지 않는다
		Instance lost = instanceIn(RUNNING);
		lost.apply(InstanceTransition.stopping(EndReason.ADMIN_STOP, "장시간 유휴"));
		lost.apply(InstanceTransition.lost(null, T0));
		assertThat(lost.getEndReason()).isEqualTo(EndReason.NODE_LOST);
		assertThat(lost.getEndMessage()).isNull();

		// 실행된 적 없이 끝난 인스턴스는 사용한 크레딧이 없다
		Instance failed = instanceIn(FAILED);
		assertThat(failed.getEndReason()).isEqualTo(EndReason.INIT_FAILED);
		assertThat(failed.getEndedAt()).isEqualTo(T0);
		assertThat(failed.accruedCredit(T0.plusSeconds(3600))).isEqualTo(new BigDecimal("0.00"));
	}

	/** to 상태로 가는 전이 하나 */
	private static InstanceTransition to(InstanceStatus to) {
		return switch (to) {
			case PROVISIONING -> InstanceTransition.provisioning(new Placement(CARD, 1920, 13));
			case RUNNING -> InstanceTransition.running(null, T0);
			case STOPPING -> InstanceTransition.stopping(EndReason.USER_STOP, null);
			case STOPPED -> InstanceTransition.stopped(EndReason.KILLED, null, T0);
			case REJECTED -> InstanceTransition.rejected(null, T0);
			case FAILED -> InstanceTransition.failed(EndReason.INIT_FAILED, null, T0);
			case LOST -> InstanceTransition.lost(null, T0);
			case REQUESTED -> throw new IllegalArgumentException("REQUESTED로 가는 전이는 없다");
		};
	}

	/** status 상태의 인스턴스. 접수 상태에서 표의 경로를 따라 status까지 전이시킨다 */
	private static Instance instanceIn(InstanceStatus status) {
		Instance instance = Instance.request(User.pending("2020112028", "이서준", "hash"),
				Tier.of("v2.micro", TierColor.BLACK, 1664, ComputeMode.SHARE, 100, new BigDecimal("50.00"), true, true),
				Image.of("PyTorch", ImageKind.RUNTIME, "registry.test.example/pytorch:1", null, null, true, true),
				"llm", "token");
		switch (status) {
			case REQUESTED -> { }
			case PROVISIONING -> instance.apply(to(PROVISIONING));
			case RUNNING, LOST -> {
				instance.apply(to(PROVISIONING));
				instance.apply(to(RUNNING));
			}
			case STOPPING, STOPPED -> instance.apply(to(STOPPING));
			case REJECTED -> instance.apply(to(REJECTED));
			case FAILED -> instance.apply(to(FAILED));
		}
		if (status == LOST || status == STOPPED) {
			instance.apply(to(status));
		}
		assertThat(instance.getStatus()).isEqualTo(status);
		return instance;
	}
}
