package CAPS.CAPS_GPU_Server_Manage.gateway.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.gateway.dto.GatewayRoutes;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import lombok.RequiredArgsConstructor;

/**
 * SSH 게이트웨이가 쓰는 접속 경로. 게이트웨이는 몇 초마다 전체를 받아 자기 설정을 다시 만든다.
 * 실행 중(RUNNING)이고 터널 포트가 정해진 인스턴스만 돌려준다. 종료를 요청한 인스턴스는 바로 경로에서 빠진다.
 * 쿼리는 인스턴스 수와 관계없이 두 개다.
 */
@Service
@RequiredArgsConstructor
public class GatewayService {

	private final InstanceRepository instanceRepository;
	private final SshKeyRepository sshKeyRepository;
	private final java.time.Clock clock;

	@Transactional(readOnly = true)
	public GatewayRoutes routes() {
		java.time.LocalDate today = java.time.LocalDate.now(clock.withZone(CAPS.CAPS_GPU_Server_Manage.user.service.UserService.SEOUL));
		// 이용 기간이 끝난 계정의 인스턴스는 멈추기 전이라도 SSH 경로를 내주지 않는다
		List<Instance> running = instanceRepository.findRunningWithTunnel().stream()
				.filter(instance -> !instance.getUser().accessEndedOn(today))
				.toList();
		Map<Long, List<String>> keys = sshKeyRepository
				.findByUserIdInOrderByUserIdAscIdAsc(running.stream().map(i -> i.getUser().getId()).distinct().toList())
				.stream()
				.collect(Collectors.groupingBy(SshKey::getUserId,
						Collectors.mapping(SshKey::getPublicKey, Collectors.toList())));
		return new GatewayRoutes(running.stream()
				.map(instance -> new GatewayRoutes.Route(instance.getSshUsername(), instance.getTunnelPort(),
						keys.getOrDefault(instance.getUser().getId(), List.of())))
				.toList());
	}
}
