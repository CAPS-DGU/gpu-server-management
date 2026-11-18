package CAPS.CAPS_GPU_Server_Manage.global.error;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiErrorResponse.FieldErrorDetail;
import lombok.extern.slf4j.Slf4j;

/** 모든 예외를 API 명세서 1.4의 오류 응답으로 바꾼다. 보안 필터에서 난 오류도 여기로 넘어온다. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(ApiException.class)
	public ResponseEntity<ApiErrorResponse> handleApi(ApiException e) {
		return respond(e.getErrorCode(), e.getMessage());
	}

	/** 요청 본문의 필드 검증 실패. 어느 필드가 왜 걸렸는지 함께 준다. */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidBody(MethodArgumentNotValidException e) {
		List<FieldErrorDetail> fieldErrors = e.getBindingResult().getFieldErrors().stream()
				.map(error -> new FieldErrorDetail(error.getField(), error.getDefaultMessage()))
				.toList();
		return ResponseEntity.badRequest().body(ApiErrorResponse.validation(fieldErrors));
	}

	/** 읽을 수 없는 본문, 형식이 다른 경로 변수 등 */
	@ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
			HandlerMethodValidationException.class })
	public ResponseEntity<ApiErrorResponse> handleBadRequest(Exception e) {
		return respond(ErrorCode.VALIDATION_FAILED);
	}

	@ExceptionHandler({ NoHandlerFoundException.class, NoResourceFoundException.class })
	public ResponseEntity<ApiErrorResponse> handleNotFound(Exception e) {
		return respond(ErrorCode.NOT_FOUND);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException e) {
		return respond(ErrorCode.METHOD_NOT_ALLOWED);
	}

	@ExceptionHandler(AuthenticationException.class)
	public ResponseEntity<ApiErrorResponse> handleUnauthenticated(AuthenticationException e) {
		return respond(ErrorCode.TOKEN_INVALID);
	}

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<ApiErrorResponse> handleAccessDenied(AccessDeniedException e) {
		return respond(ErrorCode.FORBIDDEN);
	}

	/** 위에서 다루지 않은 예외. 스프링이 상태 코드를 정해 둔 것은 그 상태로, 나머지는 500으로 답한다. */
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiErrorResponse> handleOthers(Exception e) {
		if (e instanceof ErrorResponse springError) {
			HttpStatusCode status = springError.getStatusCode();
			if (status.is4xxClientError()) {
				ErrorCode code = status.value() == HttpStatus.NOT_FOUND.value() ? ErrorCode.NOT_FOUND
						: ErrorCode.VALIDATION_FAILED;
				return ResponseEntity.status(status).body(ApiErrorResponse.of(code, code.getMessage()));
			}
		}
		log.error("처리하지 못한 예외", e);
		return respond(ErrorCode.INTERNAL_ERROR);
	}

	private ResponseEntity<ApiErrorResponse> respond(ErrorCode code) {
		return respond(code, code.getMessage());
	}

	private ResponseEntity<ApiErrorResponse> respond(ErrorCode code, String message) {
		return ResponseEntity.status(code.getStatus()).body(ApiErrorResponse.of(code, message));
	}
}
