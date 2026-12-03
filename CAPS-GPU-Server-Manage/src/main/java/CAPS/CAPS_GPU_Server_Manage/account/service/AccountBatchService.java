package CAPS.CAPS_GPU_Server_Manage.account.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.account.domain.AccountBatch;
import CAPS.CAPS_GPU_Server_Manage.account.domain.BatchOperation;
import CAPS.CAPS_GPU_Server_Manage.account.domain.BatchOutcome;
import CAPS.CAPS_GPU_Server_Manage.account.dto.BatchPreview;
import CAPS.CAPS_GPU_Server_Manage.account.dto.BatchRequest;
import CAPS.CAPS_GPU_Server_Manage.account.dto.BatchResponse;
import CAPS.CAPS_GPU_Server_Manage.account.repository.AccountBatchRepository;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.privilege.domain.Privilege;
import CAPS.CAPS_GPU_Server_Manage.privilege.service.PrivilegeService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.PasswordPolicy;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.AccountStatusService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 명단 일괄 처리: 학과의 엑셀 명단으로 계정을 만들고(신입생), 휴면으로 바꾸고(졸업, 휴학 등), 다시 활성화한다(복학 등).
 * 상황은 기능이 아니라 이름(label)이다. 미리 보기는 아무것도 바꾸지 않고, 적용은 같은 판정을 다시 해서 한 트랜잭션으로 처리하며 기록을 남긴다.
 * 이름이 있는 줄은 계정의 이름과도 맞아야 한다(공백과 대소문자 무시). 관리자 계정은 일괄 처리로 바꾸지 않는다.
 * 계정 만들기에서는 줄마다 가입 크레딧을 줄 수 있다(파일의 열, 선택). 크레딧을 줄지와 얼마를 줄지도 다른 값처럼 파일에서 정한다(정상원 결정, 2026-12-03).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountBatchService {

	/** 관리자가 준 초기 비밀번호를 쓸 수 있는 기간. 학번만 알면 남의 계정에 먼저 들어갈 수 있으므로 짧게 둔다 */
	public static final Duration INITIAL_PASSWORD_VALID = Duration.ofDays(14);
	private static final Pattern STUDENT_NO = Pattern.compile("^[a-z0-9]{4,20}$");
	private static final Pattern NAME = Pattern.compile(TextRules.PERSON_NAME);
	private static final Pattern NOT_BLANK = Pattern.compile(TextRules.NOT_BLANK);
	private static final Pattern PASSWORD = Pattern.compile(PasswordPolicy.REGEX);
	/** 가입 크레딧: 소수 둘째 자리까지의 0 이상인 숫자 */
	private static final Pattern CREDITS = Pattern.compile("^\\d{1,7}(\\.\\d{1,2})?$");
	/** 한 계정에 줄 수 있는 가입 크레딧의 상한. 관리자의 크레딧 부여(GrantRequest)와 같다 */
	private static final BigDecimal MAX_CREDITS = new BigDecimal("1000000");

	private final UserRepository userRepository;
	private final AccountBatchRepository batchRepository;
	private final AccountStatusService accountStatusService;
	private final PrivilegeService privilegeService;
	private final CreditService creditService;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;

	/** 판정한 한 줄. user는 이미 있는 계정(없으면 null), credits는 계정을 만들 때 줄 가입 크레딧(주지 않으면 null) */
	record Evaluated(BatchRequest.Row source, String studentNo, String name, BatchOutcome outcome, User user,
			BigDecimal credits) {
	}

	@Transactional(readOnly = true)
	public BatchPreview preview(BatchRequest request) {
		List<Evaluated> rows = evaluate(request);
		Map<BatchOutcome, Integer> counts = new EnumMap<>(BatchOutcome.class);
		rows.forEach(e -> counts.merge(e.outcome(), 1, Integer::sum));
		return new BatchPreview(rows.stream().map(e -> new BatchPreview.PreviewRow(e.source().row(), e.studentNo(), e.name(),
				e.outcome(), e.user() == null ? null : e.user().getName(), e.user() == null ? null : e.user().getStatus(),
				e.credits())).toList(),
				counts, (int) rows.stream().filter(e -> e.outcome().applies()).count());
	}

	@Transactional
	public BatchResponse apply(Long adminId, BatchRequest request) {
		List<Evaluated> rows = evaluate(request);
		User admin = userRepository.getReferenceById(adminId);
		Instant now = clock.instant();
		String label = request.label().strip();
		Privilege privilege = request.operation() == BatchOperation.PRIVILEGE ? privilegeService.find(request.privilegeId()) : null;
		AccountBatch batch = AccountBatch.of(request.operation(), label, blankToNull(request.fileName()), admin,
				privilege == null ? null : privilege.getId());
		// 모두 같은 초기 비밀번호면 한 번만 계산한다(BCrypt는 한 번에 수십 ms)
		String sharedHash = request.operation() == BatchOperation.CREATE && hasText(request.sharedPassword())
				&& rows.stream().anyMatch(e -> e.outcome() == BatchOutcome.CREATED)
				? passwordEncoder.encode(request.sharedPassword()) : null;
		for (Evaluated e : rows) {
			User user = e.user();
			switch (e.outcome()) {
				case CREATED -> {
					String hash = sharedHash != null ? sharedHash : passwordEncoder.encode(e.source().password());
					user = userRepository.save(User.created(e.studentNo(), e.name(), hash, roleOf(request), now.plus(INITIAL_PASSWORD_VALID)));
					user.recordApproval(admin, truncate("명단: " + label, 100), now);
					if (e.credits() != null) {
						creditService.grantStarting(user, e.credits(), admin);
					}
				}
				case MADE_DORMANT -> accountStatusService.makeDormant(user, label);
				case ACTIVATED -> accountStatusService.activate(user);
				case PRIVILEGED -> privilege.add(user);
				default -> {
				}
			}
			batch.add(e.source().row(), e.studentNo(), e.name(), e.outcome(), user, e.credits());
		}
		batchRepository.save(batch);
		log.info("명단 일괄 처리 batchId={} operation={} total={} applied={} adminId={}", batch.getId(), batch.getOperation(),
				batch.getTotal(), batch.getApplied(), adminId);
		return BatchResponse.of(batch, false);
	}

	@Transactional(readOnly = true)
	public List<BatchResponse> history() {
		return batchRepository.findTop100ByOrderByCreatedAtDescIdDesc().stream().map(b -> BatchResponse.of(b, false)).toList();
	}

	@Transactional(readOnly = true)
	public BatchResponse get(Long batchId) {
		return BatchResponse.of(batchRepository.findWithItemsById(batchId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "기록을 찾을 수 없습니다.")), true);
	}

	List<Evaluated> evaluate(BatchRequest request) {
		BatchOperation op = request.operation();
		Privilege privilege = null;
		if (op == BatchOperation.PRIVILEGE) {
			if (request.privilegeId() == null) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "어느 혜택을 줄지 골라 주세요.");
			}
			privilege = privilegeService.find(request.privilegeId());
		}
		Set<Long> members = privilege == null ? Set.of()
				: privilege.getMembers().stream().map(User::getId).collect(Collectors.toSet());
		if (op == BatchOperation.CREATE) {
			if (request.rows().size() > BatchRequest.MAX_CREATE) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "계정 만들기는 한 번에 1,000줄까지 할 수 있습니다.");
			}
			if (request.role() == Role.ADMIN) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "관리자 계정은 명단으로 만들 수 없습니다.");
			}
			if (hasText(request.sharedPassword()) && !PASSWORD.matcher(request.sharedPassword()).matches()) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "모두에게 줄 초기 비밀번호: " + PasswordPolicy.MESSAGE);
			}
		}
		List<String> ids = request.rows().stream().map(r -> normalizeId(r.studentNo())).distinct().toList();
		Map<String, User> existing = userRepository.findAllByStudentNoIn(ids).stream()
				.collect(Collectors.toMap(User::getStudentNo, Function.identity()));
		Set<String> seen = new HashSet<>();
		List<Evaluated> out = new ArrayList<>();
		for (BatchRequest.Row row : request.rows()) {
			String id = normalizeId(row.studentNo());
			String name = blankToNull(row.name() == null ? null : row.name().strip());
			User user = existing.get(id);
			BatchOutcome outcome;
			if (!STUDENT_NO.matcher(id).matches()) {
				outcome = BatchOutcome.INVALID_STUDENT_NO;
				user = null;
			} else if (!seen.add(id)) {
				outcome = BatchOutcome.DUPLICATE;
			} else {
				outcome = switch (op) {
					case CREATE -> create(request, row, name, user);
					case DORMANT -> dormant(name, user);
					case ACTIVATE -> activate(name, user);
					case PRIVILEGE -> privilege(name, user, members);
				};
			}
			// 가입 크레딧은 계정을 만드는 줄에서만 준다. 읽을 수 없는 값이면 그 줄은 만들지 않는다
			BigDecimal credits = null;
			if (outcome == BatchOutcome.CREATED) {
				credits = parseCredits(row.credits());
				if (credits == null) {
					outcome = BatchOutcome.INVALID_CREDITS;
				} else if (credits.signum() == 0) {
					credits = null;
				}
			}
			out.add(new Evaluated(row, id.length() > 20 ? id.substring(0, 20) : id, name, outcome, user, credits));
		}
		return out;
	}

	private static BatchOutcome create(BatchRequest request, BatchRequest.Row row, String name, User existing) {
		if (existing != null) {
			return BatchOutcome.EXISTS;
		}
		if (name == null) {
			return BatchOutcome.MISSING_NAME;
		}
		if (name.length() > 50 || !NAME.matcher(name).matches() || !NOT_BLANK.matcher(name).matches()) {
			return BatchOutcome.INVALID_NAME;
		}
		if (hasText(request.sharedPassword())) {
			return BatchOutcome.CREATED;
		}
		if (!hasText(row.password())) {
			return BatchOutcome.MISSING_PASSWORD;
		}
		return PASSWORD.matcher(row.password()).matches() ? BatchOutcome.CREATED : BatchOutcome.WEAK_PASSWORD;
	}

	private static BatchOutcome dormant(String name, User user) {
		BatchOutcome mismatch = match(name, user);
		if (mismatch != null) {
			return mismatch;
		}
		if (user.getRole() == Role.ADMIN) {
			return BatchOutcome.ADMIN;
		}
		if (user.getStatus() == UserStatus.DORMANT) {
			return BatchOutcome.ALREADY;
		}
		return user.getStatus() == UserStatus.ACTIVE ? BatchOutcome.MADE_DORMANT : BatchOutcome.NOT_ACTIVE;
	}

	private static BatchOutcome activate(String name, User user) {
		BatchOutcome mismatch = match(name, user);
		if (mismatch != null) {
			return mismatch;
		}
		if (user.getStatus() == UserStatus.ACTIVE) {
			return BatchOutcome.ALREADY;
		}
		return user.getStatus() == UserStatus.DORMANT ? BatchOutcome.ACTIVATED : BatchOutcome.NOT_DORMANT;
	}

	private static BatchOutcome privilege(String name, User user, Set<Long> members) {
		BatchOutcome mismatch = match(name, user);
		if (mismatch != null) {
			return mismatch;
		}
		if (members.contains(user.getId())) {
			return BatchOutcome.ALREADY;
		}
		return user.getStatus() == UserStatus.ACTIVE ? BatchOutcome.PRIVILEGED : BatchOutcome.NOT_ACTIVE;
	}

	/** 없는 학번이면 UNKNOWN, 이름이 있는데 다르면 NAME_MISMATCH, 맞으면 null */
	private static BatchOutcome match(String name, User user) {
		if (user == null) {
			return BatchOutcome.UNKNOWN;
		}
		if (name != null && !normalizeName(name).equals(normalizeName(user.getName()))) {
			return BatchOutcome.NAME_MISMATCH;
		}
		return null;
	}

	/**
	 * 파일의 칸에 적힌 가입 크레딧. 비어 있으면 0이고, 0 이상 1,000,000 이하의 숫자(소수 둘째 자리까지)가 아니면 null이다.
	 * 엑셀이 넣는 천 단위 쉼표는 읽는다.
	 */
	static BigDecimal parseCredits(String raw) {
		if (raw == null || raw.isBlank()) {
			return BigDecimal.ZERO;
		}
		String text = raw.strip().replace(",", "");
		if (!CREDITS.matcher(text).matches()) {
			return null;
		}
		BigDecimal value = new BigDecimal(text).setScale(2);
		return value.compareTo(MAX_CREDITS) > 0 ? null : value;
	}

	private static Role roleOf(BatchRequest request) {
		return request.role() == null ? Role.STUDENT : request.role();
	}

	static String normalizeId(String studentNo) {
		return studentNo == null ? "" : studentNo.strip().toLowerCase(Locale.ROOT);
	}

	static String normalizeName(String name) {
		return name == null ? "" : name.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
	}

	private static boolean hasText(String s) {
		return s != null && !s.isBlank();
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s;
	}

	private static String truncate(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max);
	}
}
