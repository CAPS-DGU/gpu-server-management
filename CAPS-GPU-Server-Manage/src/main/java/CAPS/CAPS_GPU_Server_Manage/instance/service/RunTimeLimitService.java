package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import lombok.RequiredArgsConstructor;

/**
 * 실행 시간 제한. VRAM 선택지마다 정한 시간이 지나면 인스턴스를 중지한다(선택지에 값이 없으면 제한이 없다).
 * 실행 시간에는 서버의 보고가 끊겨 과금하지 않은 시간을 넣지 않는다(쓸 수 없던 시간).
 */
@Service
@RequiredArgsConstructor
public class RunTimeLimitService {

	private final OutageService outageService;

	/** 저절로 중지될 시각. 제한이 없으면(선택지에 제한이 없음, 실행 전, 끝남) null */
	public Instant stopsAt(Instance instance, Instant now) {
		Integer hours = limitHours(instance);
		if (hours == null || instance.getStartedAt() == null || instance.getEndedAt() != null
				|| instance.getStatus() != InstanceStatus.RUNNING || instance.getGpu() == null) {
			return null;
		}
		long unbilled = outageService.unbilledSeconds(instance.getGpu().getNode().getId(), instance.getStartedAt(), now);
		return instance.getStartedAt().plus(Duration.ofHours(hours)).plusSeconds(unbilled);
	}

	/** 이 인스턴스의 실행 시간 제한(시간). 없으면 null */
	public Integer limitHours(Instance instance) {
		return instance.getTier().getRunTimeLimitHours();
	}
}
