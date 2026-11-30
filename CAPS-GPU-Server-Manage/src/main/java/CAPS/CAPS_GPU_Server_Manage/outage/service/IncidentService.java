package CAPS.CAPS_GPU_Server_Manage.outage.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.NodeOutage;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.OutageCause;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.ServiceRun;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.IncidentResponse;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.IncidentResponse.AffectedInstance;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.IncidentResponse.IncidentKind;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.IncidentResponse.NodeRef;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.IncidentResponse.Owner;
import CAPS.CAPS_GPU_Server_Manage.outage.repository.NodeOutageRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.repository.ServiceRunRepository;
import lombok.RequiredArgsConstructor;

/**
 * 관리자에게 보이는 끊김 기록: GPU 서버의 보고 끊김과 백엔드가 멈춰 있던 시간. 짧은 것도 모두 사용자에게는 서비스가 멈춘 일이라 다 보인다.
 * 확인하지 않은 것과 진행 중인 것은 관리자 개요 맨 위에 나온다.
 */
@Service
@RequiredArgsConstructor
public class IncidentService {

	/** 이 안에 시작한 다른 서버의 끊김은 같은 때로 본다 */
	private static final Duration SAME_TIME = Duration.ofMinutes(1);
	/** 서버가 돌아오고 이보다 늦게 끝난 인스턴스는 살아남았다가 나중에 끝난 것으로 본다 */
	private static final Duration SURVIVAL_MARGIN = Duration.ofMinutes(2);

	private final NodeOutageRepository outageRepository;
	private final ServiceRunRepository runRepository;
	private final InstanceRepository instanceRepository;
	private final Clock clock;

	/** attention이면 확인하지 않았거나 진행 중인 것만, 아니면 최근 것. 시작이 늦은 것부터 */
	@Transactional(readOnly = true)
	public List<IncidentResponse> list(boolean attention) {
		Instant now = clock.instant();
		List<NodeOutage> outages = attention ? outageRepository.findAttention() : outageRepository.findTop50ByOrderByStartedAtDesc();
		List<ServiceRun> runs = attention ? runRepository.findTop20ByAcknowledgedAtIsNullOrderByStartedAtDesc()
				: runRepository.findTop50ByOrderByStartedAtDesc();
		List<IncidentResponse> result = new ArrayList<>();
		result.addAll(servers(outages, now));
		for (ServiceRun run : runs) {
			backend(run).ifPresent(result::add);
		}
		result.sort(Comparator.comparing(IncidentResponse::startedAt).reversed());
		return result;
	}

	/** 확인 표시. 진행 중인 서버 끊김도 확인할 수 있고, 끝나기 전까지는 계속 목록에 남는다 */
	@Transactional
	public void acknowledge(String id, Long adminId) {
		Instant now = clock.instant();
		if (id.startsWith("server-")) {
			outageRepository.findById(parse(id, "server-")).orElseThrow(IncidentService::notFound).acknowledge(adminId, now);
		} else if (id.startsWith("backend-")) {
			runRepository.findById(parse(id, "backend-")).orElseThrow(IncidentService::notFound).acknowledge(adminId, now);
		} else {
			throw notFound();
		}
	}

	private List<IncidentResponse> servers(List<NodeOutage> outages, Instant now) {
		Set<Long> ids = new HashSet<>();
		outages.forEach(outage -> ids.addAll(outage.getInstanceIds()));
		Map<Long, Instance> instances = ids.isEmpty() ? Map.of()
				: instanceRepository.findWithUserByIdIn(ids).stream().collect(Collectors.toMap(Instance::getId, Function.identity()));
		// 같은 때 끊긴 다른 서버: 주변의 끊김을 한 번에 읽는다
		List<NodeOutage> nearby = outages.isEmpty() ? List.of()
				: outageRepository.findAllOverlapping(
						outages.stream().map(NodeOutage::getStartedAt).min(Comparator.naturalOrder()).orElseThrow().minus(SAME_TIME),
						outages.stream().map(NodeOutage::getStartedAt).max(Comparator.naturalOrder()).orElseThrow().plus(SAME_TIME));
		return outages.stream().map(outage -> server(outage, instances, nearby, now)).toList();
	}

	private IncidentResponse server(NodeOutage outage, Map<Long, Instance> instances, Collection<NodeOutage> nearby, Instant now) {
		List<String> alsoSilent = nearby.stream()
				.filter(other -> !other.getNode().getId().equals(outage.getNode().getId()))
				.filter(other -> Duration.between(other.getStartedAt(), outage.getStartedAt()).abs().compareTo(SAME_TIME) <= 0)
				.map(other -> other.getNode().getName())
				.distinct()
				.toList();
		List<AffectedInstance> affected = outage.getInstanceIds().stream()
				.map(instances::get)
				.filter(java.util.Objects::nonNull)
				.map(instance -> new AffectedInstance(instance.getId(), instance.getName(), instance.getSshUsername(),
						new Owner(instance.getUser().getId(), instance.getUser().getStudentNo(), instance.getUser().getName()),
						instance.getStatus(), survived(outage, instance)))
				.toList();
		return new IncidentResponse("server-" + outage.getId(), IncidentKind.SERVER,
				new NodeRef(outage.getNode().getId(), outage.getNode().getName()), outage.getStartedAt(), outage.getEndedAt(),
				outage.duration(now).getSeconds(), outage.getCause(), alsoSilent, affected, outage.pausesCharging(), null,
				outage.getAcknowledgedAt());
	}

	/** 서버가 돌아온 뒤에도 실행됐는지. 진행 중이면 모른다(null) */
	private static Boolean survived(NodeOutage outage, Instance instance) {
		if (outage.isOngoing()) {
			return null;
		}
		return instance.getEndedAt() == null || instance.getEndedAt().isAfter(outage.getEndedAt().plus(SURVIVAL_MARGIN));
	}

	/** 실행 하나의 시작 전, 백엔드가 멈춰 있던 시간. 첫 실행이거나 지금 실행의 시작 전 기록이 없으면 없다 */
	private Optional<IncidentResponse> backend(ServiceRun run) {
		Optional<ServiceRun> previous = runRepository.findTopByIdLessThanOrderByIdDesc(run.getId());
		if (previous.isEmpty()) {
			return Optional.empty();
		}
		Instant down = previous.get().lastSeen();
		long seconds = Math.max(Duration.between(down, run.getStartedAt()).getSeconds(), 0);
		return Optional.of(new IncidentResponse("backend-" + run.getId(), IncidentKind.BACKEND, null, down, run.getStartedAt(),
				seconds, OutageCause.BACKEND_RESTART, List.of(), List.of(), false, previous.get().getStoppedAt() != null,
				run.getAcknowledgedAt()));
	}

	private static Long parse(String id, String prefix) {
		try {
			return Long.parseLong(id.substring(prefix.length()));
		} catch (NumberFormatException e) {
			throw notFound();
		}
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND, "기록을 찾을 수 없습니다.");
	}
}
