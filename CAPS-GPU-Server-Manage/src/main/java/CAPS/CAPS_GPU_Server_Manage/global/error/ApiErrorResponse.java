package CAPS.CAPS_GPU_Server_Manage.global.error;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 오류 응답(API 명세서 1.4). fieldErrors는 VALIDATION_FAILED일 때만 포함한다. */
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
