package CAPS.CAPS_GPU_Server_Manage.lab.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabRepository;
import lombok.RequiredArgsConstructor;

/** 연구실 조회. 목록·추가·이름 수정 API는 3단계에서 더한다. */
@Service
@RequiredArgsConstructor
public class LabService {

	private final LabRepository labRepository;

	@Transactional(readOnly = true)
	public Lab getById(Long labId) {
		return labRepository.findById(labId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "연구실을 찾을 수 없습니다."));
	}
}
