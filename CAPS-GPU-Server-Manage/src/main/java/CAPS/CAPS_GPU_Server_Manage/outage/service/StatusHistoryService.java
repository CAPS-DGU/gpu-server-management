package CAPS.CAPS_GPU_Server_Manage.outage.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.notice.domain.NoticeKind;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.NoticeResponse;
import CAPS.CAPS_GPU_Server_Manage.notice.repository.NoticeRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.NodeOutage;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.ServiceRun;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.StatusHistory;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.StatusHistory.Component;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.StatusHistory.Day;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.StatusHistory.DayLevel;
import CAPS.CAPS_GPU_Server_Manage.outage.repository.NodeOutageRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.repository.ServiceRunRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;

/**
 * 상태 페이지의 90일 기록. 웹사이트(백엔드가 멈춰 있던 시간, service_run)와 GPU 서버(보고 끊김, node_outage)를 날마다 더한다.
 * 백엔드 재시작으로 생긴 서버 끊김은 서버 기록에서 빼고(그동안 서버는 쓸 수 있었다) 웹사이트 기록에 들어간다.
 * 로그인하지 않은 요청에는 서버 이름을 보이지 않는다(서버별 기록은 로그인한 사용자만).
 */
@Service
@RequiredArgsConstructor
public class StatusHistoryService {

	public static final int DAYS = 90;
	/** 이보다 짧게 멈춘 날은 MINOR, 길면 MAJOR */
	private static final long MAJOR_SECONDS = 30 * 60;
	private static final Set<NodeStatus> OFFERING = Set.of(NodeStatus.ACTIVE, NodeStatus.DRAINING);

	private final NodeOutageRepository outageRepository;
	private final ServiceRunRepository runRepository;
	private final NodeRepository nodeRepository;
	private final NoticeRepository noticeRepository;
	private final Clock clock;

	@Value("${app.status.cache-seconds:15}")
	private long cacheSeconds;
	private volatile StatusHistory cachedPublic;
	private volatile StatusHistory cachedSignedIn;

	public StatusHistory history(boolean signedIn) {
		Instant now = clock.instant();
		StatusHistory last = signedIn ? cachedSignedIn : cachedPublic;
		// 공개 페이지라 자주 불릴 수 있어 1분 담아 둔다(시험은 cache-seconds=0)
		if (last != null && cacheSeconds > 0 && last.generatedAt().plusSeconds(Math.max(cacheSeconds, 60)).isAfter(now)) {
			return last;
		}
		StatusHistory fresh = compute(signedIn, now);
		if (signedIn) {
			cachedSignedIn = fresh;
		} else {
			cachedPublic = fresh;
		}
		return fresh;
	}

	@Transactional(readOnly = true)
	public StatusHistory compute(boolean signedIn, Instant now) {
		LocalDate to = LocalDate.ofInstant(now, UserService.SEOUL);
		LocalDate from = to.minusDays(DAYS - 1);
		Instant windowStart = start(from);

		// 웹사이트: 백엔드 실행 사이의 빈 시간
		List<Interval> websiteDown = new ArrayList<>();
		Optional<ServiceRun> first = runRepository.findTopByOrderByIdAsc();
		List<ServiceRun> runs = runRepository.findByStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtAsc(
				windowStart.minus(Duration.ofDays(1)), now.plusSeconds(1));
		for (ServiceRun run : runs) {
			runRepository.findTopByIdLessThanOrderByIdDesc(run.getId())
					.ifPresent(prev -> websiteDown.add(new Interval(prev.lastSeen(), run.getStartedAt())));
		}
		Instant websiteSince = first.map(ServiceRun::getStartedAt).orElse(now);
		Component website = component("website", null, from, to, now, websiteSince, websiteDown);

		// GPU 서버: 운영 중인 서버의 끊김(백엔드 재시작 때문인 것은 뺀다)
		List<Node> nodes = nodeRepository.findAll().stream()
				.filter(n -> OFFERING.contains(n.getStatus()))
				.sorted(Comparator.comparing(Node::getName))
				.toList();
		Map<Long, List<NodeOutage>> byNode = outageRepository.findAllOverlapping(windowStart, now).stream()
				.filter(NodeOutage::pausesCharging)
				.collect(Collectors.groupingBy(o -> o.getNode().getId()));
		List<Component> servers = new ArrayList<>();
		for (Node node : nodes) {
			List<Interval> down = byNode.getOrDefault(node.getId(), List.of()).stream()
					.map(o -> new Interval(o.getStartedAt(), o.getEndedAt() == null ? now : o.getEndedAt()))
					.toList();
			servers.add(component("server-" + node.getId(), node.getName(), from, to, now, since(node), down));
		}
		Component gpu = fleet(servers, from, to);

		List<NoticeResponse> incidents = noticeRepository.findTop100ByOrderByStartsAtDescIdDesc().stream()
				.filter(n -> n.getKind() != NoticeKind.INFO)
				.filter(n -> !n.getStartsAt().isBefore(windowStart) && !n.getStartsAt().isAfter(now))
				.map(n -> NoticeResponse.of(n, now, false))
				.toList();
		return new StatusHistory(from, to, List.of(website, gpu), signedIn ? servers : null, incidents, now);
	}

	private record Interval(Instant start, Instant end) {

		long overlapSeconds(Instant from, Instant to) {
			Instant s = start.isBefore(from) ? from : start;
			Instant e = end.isAfter(to) ? to : end;
			return Math.max(Duration.between(s, e).getSeconds(), 0);
		}
	}

	/** 기록이 있는 시간(since 이후, 지금까지) 안에서 날마다 멈춘 시간을 더한다 */
	private static Component component(String key, String name, LocalDate from, LocalDate to, Instant now, Instant since,
			List<Interval> down) {
		List<Day> days = new ArrayList<>();
		long covered = 0;
		long downTotal = 0;
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
			Instant dayStart = max(start(d), since);
			Instant dayEnd = min(start(d.plusDays(1)), now);
			if (!dayStart.isBefore(dayEnd)) {
				days.add(new Day(d, 0, DayLevel.NONE));
				continue;
			}
			long seconds = down.stream().mapToLong(i -> i.overlapSeconds(dayStart, dayEnd)).sum();
			covered += Duration.between(dayStart, dayEnd).getSeconds();
			downTotal += seconds;
			days.add(new Day(d, seconds, level(seconds)));
		}
		return new Component(key, name, uptime(covered, downTotal), days);
	}

	/** GPU 서버 전체: 날마다 서버별 멈춘 시간의 평균(그날 기록이 있는 서버만). 서버가 없으면 기록 없음 */
	private static Component fleet(List<Component> servers, LocalDate from, LocalDate to) {
		List<Day> days = new ArrayList<>();
		long dayCount = 0;
		long downTotal = 0;
		int index = 0;
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1), index++) {
			int i = index;
			List<Day> withData = servers.stream().map(s -> s.days().get(i)).filter(day -> day.level() != DayLevel.NONE).toList();
			if (withData.isEmpty()) {
				days.add(new Day(d, 0, DayLevel.NONE));
				continue;
			}
			long seconds = withData.stream().mapToLong(Day::downSeconds).sum() / withData.size();
			dayCount++;
			downTotal += seconds;
			days.add(new Day(d, seconds, level(seconds)));
		}
		// 정상 비율: 기록이 있는 서버들의 정상 비율 평균
		BigDecimal uptime = servers.isEmpty() ? null : servers.stream().map(Component::uptimePct)
				.filter(java.util.Objects::nonNull)
				.reduce(BigDecimal.ZERO, BigDecimal::add)
				.divide(BigDecimal.valueOf(Math.max(servers.stream().filter(s -> s.uptimePct() != null).count(), 1)), 2, RoundingMode.DOWN);
		return new Component("gpu", null, dayCount == 0 ? null : uptime, days);
	}

	private static DayLevel level(long downSeconds) {
		return downSeconds == 0 ? DayLevel.OK : downSeconds < MAJOR_SECONDS ? DayLevel.MINOR : DayLevel.MAJOR;
	}

	/** 정상 비율(%). 내림해서 조금이라도 멈췄으면 100.00이 되지 않는다 */
	private static BigDecimal uptime(long covered, long down) {
		if (covered <= 0) {
			return null;
		}
		return BigDecimal.valueOf(covered - down).multiply(BigDecimal.valueOf(100))
				.divide(BigDecimal.valueOf(covered), 2, RoundingMode.DOWN);
	}

	private static Instant since(Node node) {
		return node.getRegisteredAt() != null ? node.getRegisteredAt() : node.getCreatedAt();
	}

	private static Instant start(LocalDate date) {
		return date.atStartOfDay(UserService.SEOUL).toInstant();
	}

	private static Instant max(Instant a, Instant b) {
		return a.isAfter(b) ? a : b;
	}

	private static Instant min(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}
}
