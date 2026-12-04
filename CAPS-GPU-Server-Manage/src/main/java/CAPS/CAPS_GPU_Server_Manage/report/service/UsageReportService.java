package CAPS.CAPS_GPU_Server_Manage.report.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport.GpuCapacity;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport.InstanceUsage;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport.NotStarted;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport.Ref;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport.UserRef;
import CAPS.CAPS_GPU_Server_Manage.report.repository.UsageReportQuery;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 기간 사용 보고서. 묶는 방법(연구실, 반, 사용자, 장비, 티어)은 화면이 고르므로 여기서는 인스턴스와 카드별 원자료만 계산한다.
 * 한 학기의 인스턴스는 수백에서 수천 개라 한 번에 읽어도 된다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UsageReportService {

	/** 보고서의 날짜는 서울 기준이다(가입 명단의 유효 기한과 같다). */
	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
	/** 한 번에 볼 수 있는 가장 긴 기간(일) */
	public static final int MAX_DAYS = 400;

	private final UsageReportQuery query;
	private final ObjectMapper objectMapper;
	private final Clock clock;
	private final CAPS.CAPS_GPU_Server_Manage.privilege.repository.PrivilegeRepository privilegeRepository;

	public UsageReport usage(LocalDate from, LocalDate to) {
		return build(from, to, null);
	}

	/** 내 사용 내역: 내 인스턴스만, 카드 용량과 거절 수는 비운다 */
	public UsageReport usageOf(Long userId, LocalDate from, LocalDate to) {
		return build(from, to, userId);
	}

	private UsageReport build(LocalDate from, LocalDate to, Long userId) {
		if (from == null || to == null || to.isBefore(from)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "기간의 시작일과 종료일을 확인해 주세요. 종료일은 시작일과 같거나 뒤여야 합니다.");
		}
		if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "기간은 " + MAX_DAYS + "일까지 볼 수 있습니다.");
		}
		Instant now = clock.instant();
		Instant start = from.atStartOfDay(ZONE).toInstant();
		Instant end = min(to.plusDays(1).atStartOfDay(ZONE).toInstant(), now);
		if (!end.isAfter(start)) {
			return new UsageReport(from, to, start, start, now, List.of(), List.of(), List.of()); // 아직 오지 않은 기간
		}

		List<Instance> instances = query.instancesOverlapping(start, end, userId);
		// 사용자의 혜택(수업, 연구과제 등). 여럿이면 주간 크레딧이 가장 큰 것 하나(그 혜택이 크레딧을 준다)
		Map<Long, Ref> privilegeOf = new HashMap<>();
		List<Long> userIds = instances.stream().map(i -> i.getUser().getId()).distinct().toList();
		if (!userIds.isEmpty()) {
			for (Object[] row : privilegeRepository.findNamesOf(userIds)) {
				privilegeOf.putIfAbsent((Long) row[2], new Ref((Long) row[0], (String) row[1]));
			}
		}
		List<InstanceUsage> usages = new ArrayList<>();
		for (Instance i : instances) {
			usages.add(toUsage(i, privilegeOf.get(i.getUser().getId()), start, end));
		}

		if (userId != null) {
			return new UsageReport(from, to, start, end, now, usages, List.of(), List.of());
		}

		List<Gpu> gpus = query.offeringGpus();
		Map<Long, List<Event>> eventsByNode = new HashMap<>();
		for (Event e : query.nodeOnlineEvents(gpus.stream().map(g -> g.getNode().getId()).distinct().toList(), end)) {
			eventsByNode.computeIfAbsent(e.getNode().getId(), k -> new ArrayList<>()).add(e);
		}
		List<GpuCapacity> capacities = new ArrayList<>();
		for (Gpu g : gpus) {
			Instant from0 = max(start, g.getCreatedAt());
			long seconds = seconds(from0, end);
			long offline = seconds == 0 ? 0 : offlineSeconds(eventsByNode.getOrDefault(g.getNode().getId(), List.of()), from0, end);
			Node n = g.getNode();
			capacities.add(new GpuCapacity(g.getId(), g.getModel().getName(), g.getDeviceIndex(), g.getPoolMib(),
					new Ref(n.getId(), n.getName()), ref(n.getLab()), seconds, offline));
		}

		List<NotStarted> notStarted = query.notStartedByTier(start, end).stream()
				.map(t -> new NotStarted(new Ref(t.get(QTier.tier.id), t.get(QTier.tier.name)),
						t.get(QInstance.instance.count())))
				.toList();
		return new UsageReport(from, to, start, end, now, usages, capacities, notStarted);
	}

	private InstanceUsage toUsage(Instance i, Ref privilege, Instant start, Instant end) {
		Instant runEnd = i.getEndedAt() == null ? end : min(i.getEndedAt(), end);
		long seconds = seconds(max(i.getStartedAt(), start), runEnd);
		BigDecimal credits = i.getCreditPerHour()
				.multiply(BigDecimal.valueOf(seconds))
				.divide(BigDecimal.valueOf(3600), 2, RoundingMode.HALF_UP);
		User u = i.getUser();
		Gpu g = i.getGpu();
		Integer poolMib = g == null ? null : g.getPoolMib();
		int debitMib;
		if (g == null) {
			debitMib = i.getUsableMib();
		} else if (i.getVramLimitMib() == null) {
			debitMib = g.getPoolMib(); // 메모리 제한 없이 카드를 통째로 받은 인스턴스
		} else {
			debitMib = Math.min(i.getVramLimitMib() + g.getModel().getMarginMib(), g.getPoolMib());
		}
		Node n = g == null ? null : g.getNode();
		return new InstanceUsage(i.getId(), i.getName(), i.getSshUsername(), i.getStatus(),
				new UserRef(u.getId(), u.getStudentNo(), u.getName(), ref(u.getLab()), privilege),
				new Ref(i.getTier().getId(), i.getTier().getName()),
				n == null ? null : new Ref(n.getId(), n.getName()), n == null ? null : ref(n.getLab()),
				g == null ? null : g.getId(), poolMib, debitMib, i.getUsableMib(), i.getStartedAt(), i.getEndedAt(),
				seconds, credits);
	}

	/**
	 * 보고가 끊겼던 시간 중 [from, to)에 든 초. 끊김은 NODE_OFFLINE의 마지막 보고 시각(없으면 이벤트 시각)부터
	 * 다음 NODE_ONLINE까지이고, 아직 재개되지 않았으면 to까지다.
	 */
	long offlineSeconds(List<Event> events, Instant from, Instant to) {
		long total = 0;
		Instant offSince = null;
		for (Event e : events) {
			if (e.getType() == EventType.NODE_OFFLINE) {
				if (offSince == null) {
					offSince = lastReportOf(e);
				}
			} else if (e.getType() == EventType.NODE_ONLINE && offSince != null) {
				total += seconds(max(offSince, from), min(e.getCreatedAt(), to));
				offSince = null;
			}
		}
		if (offSince != null) {
			total += seconds(max(offSince, from), to);
		}
		return total;
	}

	private Instant lastReportOf(Event offline) {
		if (offline.getPayload() != null) {
			try {
				JsonNode last = objectMapper.readTree(offline.getPayload()).get("lastHeartbeatAt");
				if (last != null && last.isString()) {
					return Instant.parse(last.asString());
				}
			} catch (RuntimeException ignored) {
				// 형식이 다르면 이벤트 시각으로 센다
			}
		}
		return offline.getCreatedAt();
	}

	private static Ref ref(Lab lab) {
		return lab == null ? null : new Ref(lab.getId(), lab.getName());
	}

	private static long seconds(Instant from, Instant to) {
		return Math.max(0, Duration.between(from, to).getSeconds());
	}

	private static Instant min(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}

	private static Instant max(Instant a, Instant b) {
		return a.isAfter(b) ? a : b;
	}
}
