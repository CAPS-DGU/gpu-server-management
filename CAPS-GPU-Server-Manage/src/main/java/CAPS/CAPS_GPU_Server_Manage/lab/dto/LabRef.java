package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;

/** 다른 응답 안에 들어가는 연구실의 짧은 표현 */
public record LabRef(Long id, String name) {

	/** 소속이 없으면 null */
	public static LabRef from(Lab lab) {
		return lab == null ? null : new LabRef(lab.getId(), lab.getName());
	}
}
