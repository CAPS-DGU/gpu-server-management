package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceSettingRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import lombok.RequiredArgsConstructor;

/**
 * 실행 시간 제한과 자동 중지. VRAM 선택지에 정한 시간(없으면 제한 없음)과 사용자가 인스턴스에 정한 자동 중지 시간 중
 * 먼저 닿는 쪽에서 인스턴스를 중지한다. 실행 시간에는 서버의 보고가 끊겨 과금하지 않은 시간을 넣지 않는다(쓸 수 없던 시간).
 */
@Service
@RequiredArgsConstructor
public class RunTimeLimitService {

	private final OutageService outageService;
	private final InstanceSettingRepository settingRepository;

	/** 인스턴스에 적용되는 시간. own이면 사용자의 자동 중지 설정, 아니면 선택지의 실행 시간 제한이다 */
	public record Limit(int hours, boolean own) {
	}

	/** 저절로 중지될 시각. 없으면(제한도 자동 중지도 없음, 실행 전, 끝남) null */
	public Instant stopsAt(Instance instance, Instant now) {
		if (!runs(instance)) {
			return null;
		}
		Limit limit = limit(instance);
		return limit == null ? null : stopsAt(instance, limit.hours(), now);
	}

	/** 실행 중인 인스턴스가 hours시간에서 중지된다면 그 시각. 실행 중이 아니면 null */
	public Instant stopsAt(Instance instance, int hours, Instant now) {
		if (!runs(instance)) {
			return null;
		}
		long unbilled = outageService.unbilledSeconds(instance.getGpu().getNode().getId(), instance.getStartedAt(), now);
		return instance.getStartedAt().plus(Duration.ofHours(hours)).plusSeconds(unbilled);
	}

	/** 이 인스턴스에 적용되는 시간: 선택지의 제한과 자동 중지 설정 중 짧은 쪽. 둘 다 없으면 null */
	public Limit limit(Instance instance) {
		Integer tier = instance.getTier().getRunTimeLimitHours();
		Integer own = settingRepository.findById(instance.getSshUsername()).map(InstanceSetting::getAutoStopHours).orElse(null);
		if (own != null && (tier == null || own < tier)) {
			return new Limit(own, true);
		}
		return tier == null ? null : new Limit(tier, false);
	}

	private static boolean runs(Instance instance) {
		return instance.getStartedAt() != null && instance.getEndedAt() == null
				&& instance.getStatus() == InstanceStatus.RUNNING && instance.getGpu() != null;
	}
}
