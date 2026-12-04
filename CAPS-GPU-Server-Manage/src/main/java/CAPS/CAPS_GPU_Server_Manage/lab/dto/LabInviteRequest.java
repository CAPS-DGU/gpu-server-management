package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 연구실 초대. 초대할 사람의 학번을 입력한다 */
public record LabInviteRequest(
		@NotBlank(message = "학번을 입력해 주세요.") @Size(max = 20, message = "학번은 20자까지 입력할 수 있습니다.") String studentNo) {
}
