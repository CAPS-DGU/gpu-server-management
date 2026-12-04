package CAPS.CAPS_GPU_Server_Manage.lab.service;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabNameRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 연구실 조회, 목록, 추가, 이름 수정. 삭제는 없다(이름을 바꿔 계속 사용한다). */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabService {

	private final LabRepository labRepository;
	private final CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository userRepository;
	private final CAPS.CAPS_GPU_Server_Manage.credit.service.LabCreditService labCreditService;
	private final java.time.Clock clock;

	@Transactional(readOnly = true)
	public Lab getById(Long labId) {
		return labRepository.findById(labId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "연구실을 찾을 수 없습니다."));
	}

	/** 연구실 목록. 구성원 수, 장비 수, 구성원의 정산된 잔액 합, 주 크레딧과 이번 주에 쓴 양, 책임자를 포함한다. */
	@Transactional(readOnly = true)
	public List<LabResponse> list() {
		java.util.Map<Long, List<CAPS.CAPS_GPU_Server_Manage.lab.dto.MyLabResponse.Person>> heads = new java.util.HashMap<>();
		userRepository.findByLabHeadTrueOrderByNameAscIdAsc().forEach(head -> heads
				.computeIfAbsent(head.getLab().getId(), id -> new java.util.ArrayList<>())
				.add(CAPS.CAPS_GPU_Server_Manage.lab.dto.MyLabResponse.Person.from(head)));
		java.time.Instant now = clock.instant();
		return labRepository.findAllWithStats().stream()
				.map(row -> row.with(labCreditService.used(row.id(), now), heads.get(row.id())))
				.toList();
	}

	/**
	 * 연구실의 주 크레딧을 정한다. 바로 적용되고(이번 주에 이미 쓴 양은 그대로 센다) 0이면 연구실 크레딧을 쓰지 않는다.
	 * 줄여서 이번 주에 쓴 양보다 작아지면, 크레딧 강제가 켜져 있을 때 연구실 크레딧으로 실행 중인 인스턴스가 다음 확인(1분) 때 중지된다.
	 */
	@Transactional
	public LabResponse changeCredits(Long adminId, Long labId, CAPS.CAPS_GPU_Server_Manage.lab.dto.LabCreditsRequest request) {
		Lab lab = labCreditService.lock(labId);
		java.math.BigDecimal before = lab.getWeeklyCredits();
		lab.changeWeeklyCredits(request.weeklyCredits());
		labRepository.flush();
		log.info("연구실 주 크레딧 변경 labId={} before={} after={} adminId={}", labId, before, lab.getWeeklyCredits(), adminId);
		return withCredits(labId);
	}

	private LabResponse withCredits(Long labId) {
		LabResponse row = labRepository.findWithStats(labId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "연구실을 찾을 수 없습니다."));
		return row.with(labCreditService.used(labId, clock.instant()),
				userRepository.findByLabIdAndLabHeadTrueOrderByNameAscIdAsc(labId).stream()
						.map(CAPS.CAPS_GPU_Server_Manage.lab.dto.MyLabResponse.Person::from).toList());
	}

	@Transactional
	public LabResponse create(Long adminId, LabNameRequest request) {
		String name = request.name().strip();
		if (labRepository.existsByName(name)) {
			throw new ApiException(ErrorCode.LAB_NAME_DUPLICATED);
		}
		Lab lab = saveUniqueName(Lab.of(name));
		log.info("연구실 추가 labId={} adminId={}", lab.getId(), adminId);
		return LabResponse.created(lab);
	}

	/** 이름을 수정한다. 현재 이름과 같으면 아무것도 하지 않는다. */
	@Transactional
	public LabResponse rename(Long adminId, Long labId, LabNameRequest request) {
		Lab lab = getById(labId);
		String name = request.name().strip();
		if (!name.equals(lab.getName())) {
			if (labRepository.existsByNameAndIdNot(name, labId)) {
				throw new ApiException(ErrorCode.LAB_NAME_DUPLICATED);
			}
			lab.rename(name);
			saveUniqueName(lab);
			log.info("연구실 이름 수정 labId={} adminId={}", labId, adminId);
		}
		return withCredits(labId);
	}

	/**
	 * 커밋을 기다리지 않고 바로 저장한다(flush). 중복 확인과 저장 사이에 다른 요청이 같은 이름을 먼저 저장했다면
	 * 유니크 제약 위반이 여기서 발생하고, 이를 LAB_NAME_DUPLICATED로 바꿔 던진다.
	 */
	private Lab saveUniqueName(Lab lab) {
		try {
			return labRepository.saveAndFlush(lab);
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isUniqueViolation(e)) {
				throw new ApiException(ErrorCode.LAB_NAME_DUPLICATED);
			}
			throw e;
		}
	}
}
