package CAPS.CAPS_GPU_Server_Manage.global.error;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		오류 응답. `code`는 오류 코드, `message`는 사용자에게 보여 줄 수 있는 문장이다.
		`fieldErrors`는 요청 본문의 필드 검증에 실패했을 때만 포함한다. 본문을 읽을 수 없거나 경로 변수, 쿼리 파라미터의 형식이 잘못된 `VALIDATION_FAILED`에는 없다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(String code, String message, List<FieldErrorDetail> fieldErrors) {

	/** 입력 검증에 실패한 필드와 이유 */
	public record FieldErrorDetail(String field, String message) {
	}

	public static ApiErrorResponse of(ErrorCode code, String message) {
		return new ApiErrorResponse(code.name(), message, null);
	}

	public static ApiErrorResponse validation(List<FieldErrorDetail> fieldErrors) {
		return new ApiErrorResponse(ErrorCode.VALIDATION_FAILED.name(), ErrorCode.VALIDATION_FAILED.getMessage(),
				fieldErrors);
	}
}
