package CAPS.CAPS_GPU_Server_Manage.user.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 사용자 역할 */
@Schema(enumAsRef = true, description = """
		사용자 역할. `STUDENT`는 수강생(가입 직후의 기본값), `RESEARCHER`는 연구자, `ADMIN`은 관리자다.""")
public enum Role {
	/** 실습 수강생. 가입 직후의 기본값 */
	STUDENT,
	/** 연구자 */
	RESEARCHER,
	/** 관리자 */
	ADMIN
}
