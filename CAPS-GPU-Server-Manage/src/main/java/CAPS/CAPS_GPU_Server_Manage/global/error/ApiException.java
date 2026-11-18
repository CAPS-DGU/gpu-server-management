package CAPS.CAPS_GPU_Server_Manage.global.error;

import lombok.Getter;

/** 오류 코드를 실어 던지는 예외. GlobalExceptionHandler가 오류 응답으로 바꾼다. */
@Getter
public class ApiException extends RuntimeException {

	private final ErrorCode errorCode;

	public ApiException(ErrorCode errorCode) {
		this(errorCode, errorCode.getMessage());
	}

	public ApiException(ErrorCode errorCode, String message) {
		super(message);
		this.errorCode = errorCode;
	}
}
