package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;

/** 다른 응답에 포함되는 연구실 요약 정보 */
public record LabRef(Long id, String name) {

	/** 소속이 없으면 null */
	public static LabRef from(Lab lab) {
		return lab == null ? null : new LabRef(lab.getId(), lab.getName());
	}
}
