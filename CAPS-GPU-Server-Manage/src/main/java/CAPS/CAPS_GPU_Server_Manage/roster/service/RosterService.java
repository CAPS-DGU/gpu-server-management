package CAPS.CAPS_GPU_Server_Manage.roster.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.GrantRequest;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import CAPS.CAPS_GPU_Server_Manage.roster.domain.Roster;
import CAPS.CAPS_GPU_Server_Manage.roster.domain.RosterEntry;
import CAPS.CAPS_GPU_Server_Manage.roster.dto.RosterEntryRow;
import CAPS.CAPS_GPU_Server_Manage.roster.dto.RosterRequest;
import CAPS.CAPS_GPU_Server_Manage.roster.dto.RosterResponse;
import CAPS.CAPS_GPU_Server_Manage.roster.repository.RosterEntryRepository;
import CAPS.CAPS_GPU_Server_Manage.roster.repository.RosterRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AdminUserResponse.RosterHint;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 가입 명단. 명단에 있는 학번(과 이름)으로 가입하면 관리자를 기다리지 않고 명단의 역할, 소속, 시작 크레딧으로 승인한다.
 * 명단 항목은 한 번만 쓴다(같은 학번으로 다른 사람이 먼저 가입하는 것을 막을 수는 없으므로, 이름까지 맞추고 승인 경로를 남긴다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RosterService {

	private static final Pattern STUDENT_NO = Pattern.compile("^[a-z0-9]{4,20}$");

	private final RosterRepository rosterRepository;
	private final RosterEntryRepository entryRepository;
	private final UserRepository userRepository;
	private final LabService labService;
	private final CreditService creditService;
	private final Clock clock;

	@Transactional
	public RosterResponse create(Long adminId, RosterRequest request) {
		if (request.role() != Role.STUDENT && request.role() != Role.RESEARCHER) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "명단의 역할은 수강생 또는 연구자만 지정할 수 있습니다.");
		}
		Map<String, String> rows = new LinkedHashMap<>();
		List<String> invalid = new ArrayList<>();
		for (RosterRequest.Entry entry : request.entries()) {
			String studentNo = entry.studentNo().strip().toLowerCase(Locale.ROOT);
			if (!STUDENT_NO.matcher(studentNo).matches()) {
				invalid.add(entry.studentNo().strip());
				continue;
			}
			String name = entry.name() == null || entry.name().isBlank() ? null : entry.name().strip();
			rows.putIfAbsent(studentNo, name);
		}
		if (!invalid.isEmpty()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "학번 형식이 아닌 행이 " + invalid.size() + "개 있습니다: "
					+ String.join(", ", invalid.subList(0, Math.min(5, invalid.size()))));
		}
		Lab lab = request.labId() == null ? null : labService.getById(request.labId());
		BigDecimal credits = request.startingCredits() == null ? BigDecimal.ZERO : request.startingCredits().setScale(2);
		Roster roster = rosterRepository.save(Roster.create(request.name().strip(),
				request.note() == null || request.note().isBlank() ? null : request.note().strip(), request.role(), lab, credits,
				request.validUntil(), request.accessUntil(), userRepository.getReferenceById(adminId)));
		entryRepository.saveAll(rows.entrySet().stream()
				.map(row -> RosterEntry.of(roster, row.getKey(), row.getValue()))
				.toList());
		log.info("가입 명단 등록 rosterId={} entries={} adminId={}", roster.getId(), rows.size(), adminId);
		return toResponse(roster, rows.size(), 0);
	}

	@Transactional(readOnly = true)
	public List<RosterResponse> list() {
		Map<Long, long[]> counts = new HashMap<>();
		for (Object[] row : rosterRepository.countEntries()) {
			counts.put((Long) row[0], new long[] { (Long) row[1], (Long) row[2] });
		}
		return rosterRepository.findAllByOrderByCreatedAtDesc().stream()
				.map(roster -> {
					long[] c = counts.getOrDefault(roster.getId(), new long[2]);
					return toResponse(roster, c[0], c[1]);
				})
				.toList();
	}

	@Transactional(readOnly = true)
	public PageResponse<RosterEntryRow> entries(Long rosterId, Pageable pageable) {
		Roster roster = find(rosterId);
		org.springframework.data.domain.Page<RosterEntry> page = entryRepository.findPageByRosterId(rosterId, pageable);
		ClassView view = classView(page.getContent(), roster.getCreatedAt());
		return PageResponse.from(page.map(e -> {
			User account = view.accounts().get(e.getStudentNo());
			return RosterEntryRow.from(e, accountState(e, account), account == null ? null : view.usage().get(account.getId()));
		}));
	}

	/**
	 * 명단의 반(class) 보기를 CSV로. 학과에 보고하거나 성적 처리에 쓰는 표다. 엑셀이 한글을 바로 읽도록 UTF-8 BOM을 붙인다.
	 * 열: 학번, 명단의 이름, 계정(이 명단으로 승인 / 이미 있던 계정 / 없음), 계정 이름, 활성 인스턴스, 사용 시간(시간), 쓴 크레딧
	 */
	@Transactional(readOnly = true)
	public String exportCsv(Long rosterId) {
		Roster roster = find(rosterId);
		List<RosterEntry> entries = entryRepository.findAllByRosterId(rosterId);
		ClassView view = classView(entries, roster.getCreatedAt());
		StringBuilder csv = new StringBuilder("\uFEFFstudent_id,name_on_roster,account,account_name,active_instances,hours_used,credits_used\r\n");
		for (RosterEntry e : entries) {
			User account = view.accounts().get(e.getStudentNo());
			RosterEntryRow.Usage u = account == null ? null : view.usage().get(account.getId());
			csv.append(cell(e.getStudentNo())).append(',').append(cell(e.getName())).append(',')
					.append(switch (accountState(e, account)) {
						case "VIA_ROSTER" -> "via roster";
						case "EXISTING" -> "existing";
						default -> "none";
					}).append(',')
					.append(cell(account == null ? null : account.getName())).append(',')
					.append(u == null ? "" : String.valueOf(u.activeInstances())).append(',')
					.append(u == null ? "" : String.format(java.util.Locale.ROOT, "%.2f", u.hours())).append(',')
					.append(u == null ? "" : u.credits().toPlainString()).append("\r\n");
		}
		return csv.toString();
	}

	private record ClassView(Map<String, User> accounts, Map<Long, RosterEntryRow.Usage> usage) {
	}

	private static String accountState(RosterEntry entry, User account) {
		return entry.isUsed() ? "VIA_ROSTER" : account != null ? "EXISTING" : "NONE";
	}

	/** 명단의 학번마다 계정(이 명단으로 승인됐거나 이미 있던 계정)과 그 사용량 */
	private ClassView classView(Collection<RosterEntry> entries, Instant since) {
		Map<String, User> accounts = new HashMap<>();
		List<String> unlinked = new ArrayList<>();
		for (RosterEntry e : entries) {
			if (e.isUsed()) {
				accounts.put(e.getStudentNo(), e.getUsedBy());
			} else {
				unlinked.add(e.getStudentNo());
			}
		}
		if (!unlinked.isEmpty()) {
			userRepository.findByStudentNoIn(unlinked).forEach(u -> accounts.put(u.getStudentNo(), u));
		}
		List<Long> userIds = accounts.values().stream().map(User::getId).toList();
		Map<Long, RosterEntryRow.Usage> out = new HashMap<>();
		if (userIds.isEmpty()) {
			return new ClassView(accounts, out);
		}
		Map<Long, BigDecimal> credits = new HashMap<>();
		for (Object[] row : entryRepository.creditUsage(userIds, since)) {
			credits.put(((Number) row[0]).longValue(), new BigDecimal(row[1].toString()).setScale(2, java.math.RoundingMode.HALF_UP));
		}
		Map<Long, int[]> active = new HashMap<>();
		Map<Long, Double> seconds = new HashMap<>();
		for (Object[] row : entryRepository.instanceUsage(userIds, since)) {
			long id = ((Number) row[0]).longValue();
			active.put(id, new int[] { ((Number) row[1]).intValue() });
			seconds.put(id, ((Number) row[2]).doubleValue());
		}
		for (Long id : userIds) {
			out.put(id, new RosterEntryRow.Usage(active.getOrDefault(id, new int[1])[0],
					Math.round(seconds.getOrDefault(id, 0.0) / 36.0) / 100.0, credits.getOrDefault(id, BigDecimal.ZERO.setScale(2))));
		}
		return new ClassView(accounts, out);
	}

	/** CSV 칸: 쉼표, 따옴표, 줄바꿈이 있으면 따옴표로 감싼다. 엑셀이 수식으로 읽지 않게 =,+,-,@로 시작하면 '를 붙인다 */
	private static String cell(String value) {
		if (value == null) {
			return "";
		}
		// 첫 글자로 판단한다(정규식의 .는 줄바꿈을 넘지 못해 '=…\n…'을 놓쳤다). 탭과 CR로 시작하는 값도 수식이 될 수 있다
		String v = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
		return v.matches(".*[,\"\r\n].*") ? '"' + v.replace("\"", "\"\"") + '"' : v;
	}

	/** 명단을 지운다. 이미 승인된 계정은 그대로이고 승인 경로(명단 이름)도 남는다 */
	@Transactional
	public void delete(Long adminId, Long rosterId) {
		rosterRepository.delete(find(rosterId));
		log.info("가입 명단 삭제 rosterId={} adminId={}", rosterId, adminId);
	}

	/** 가입한 계정이 지금 유효한 명단에 있으면 바로 승인한다. 승인했으면 그 명단을 반환한다 */
	@Transactional
	public Optional<Roster> approveOnSignup(User user) {
		Instant now = clock.instant();
		for (RosterEntry entry : entryRepository.findByStudentNo(user.getStudentNo())) {
			if (usable(entry, user, now)) {
				approve(entry, user, now);
				return Optional.of(entry.getRoster());
			}
		}
		return Optional.empty();
	}

	/** 명단을 올리기 전에 가입해 기다리는 계정 중 이 명단과 맞는 계정을 모두 승인한다 */
	@Transactional
	public int approveWaiting(Long adminId, Long rosterId) {
		Roster roster = find(rosterId);
		Instant now = clock.instant();
		if (!roster.isValidAt(now)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "기한이 지난 명단입니다.");
		}
		Map<String, RosterEntry> unused = new HashMap<>();
		for (RosterEntry entry : entryRepository.findByRosterIdAndUsedByIsNull(rosterId)) {
			unused.put(entry.getStudentNo(), entry);
		}
		int approved = 0;
		for (User user : userRepository.findByStatusAndStudentNoIn(UserStatus.PENDING, unused.keySet())) {
			RosterEntry entry = unused.get(user.getStudentNo());
			if (entry != null && entry.nameMatches(user.getName())) {
				approve(entry, user, now);
				approved++;
			}
		}
		log.info("가입 명단으로 대기 계정 승인 rosterId={} approved={} adminId={}", rosterId, approved, adminId);
		return approved;
	}

	/** 승인 대기 계정마다, 학번이 명단에 있으면 왜 자동 승인되지 않았는지(또는 지금 승인할 수 있는지) */
	@Transactional(readOnly = true)
	public Map<Long, RosterHint> hintsFor(Collection<User> users) {
		Map<String, User> pending = new HashMap<>();
		users.stream().filter(User::isPending).forEach(user -> pending.put(user.getStudentNo(), user));
		Map<Long, RosterHint> hints = new HashMap<>();
		if (pending.isEmpty()) {
			return hints;
		}
		Instant now = clock.instant();
		for (RosterEntry entry : entryRepository.findByStudentNoIn(pending.keySet())) {
			User user = pending.get(entry.getStudentNo());
			String status = usable(entry, user, now) ? "MATCH"
					: entry.isUsed() ? "USED"
							: !entry.getRoster().isValidAt(now) ? "EXPIRED" : "NAME_MISMATCH";
			RosterHint current = hints.get(user.getId());
			// 승인할 수 있는 명단이 있으면 그것을 보여 준다. 없으면 가장 최근 명단의 이유
			if (current == null || ("MATCH".equals(status) && !"MATCH".equals(current.status()))) {
				hints.put(user.getId(), new RosterHint(status, entry.getRoster().getId(), entry.getRoster().getName()));
			}
		}
		return hints;
	}

	private static boolean usable(RosterEntry entry, User user, Instant now) {
		return !entry.isUsed() && entry.getRoster().isValidAt(now) && entry.nameMatches(user.getName());
	}

	private void approve(RosterEntry entry, User user, Instant now) {
		Roster roster = entry.getRoster();
		user.approve(roster.getRole(), roster.getLab());
		user.recordApproval(null, roster.getName(), now);
		if (roster.getAccessUntil() != null) {
			user.changeAccessUntil(roster.getAccessUntil());
		}
		entry.use(user, now);
		if (roster.getStartingCredits().signum() > 0 && roster.getCreatedBy() != null) {
			creditService.grant(roster.getCreatedBy().getId(),
					new GrantRequest(List.of(user.getId()), CreditType.GRANT, roster.getStartingCredits(), roster.getName()));
		}
		log.info("가입 명단으로 승인 userId={} rosterId={}", user.getId(), roster.getId());
	}

	private Roster find(Long rosterId) {
		return rosterRepository.findById(rosterId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private RosterResponse toResponse(Roster roster, long entries, long used) {
		Instant now = clock.instant();
		long waiting = 0;
		if (roster.isValidAt(now) && used < entries) {
			Map<String, RosterEntry> unused = new HashMap<>();
			entryRepository.findByRosterIdAndUsedByIsNull(roster.getId()).forEach(e -> unused.put(e.getStudentNo(), e));
			waiting = userRepository.findByStatusAndStudentNoIn(UserStatus.PENDING, unused.keySet()).stream()
					.filter(user -> unused.get(user.getStudentNo()).nameMatches(user.getName()))
					.count();
		}
		return RosterResponse.of(roster, roster.isValidAt(now), entries, used, waiting);
	}
}
