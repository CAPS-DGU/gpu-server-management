package CAPS.CAPS_GPU_Server_Manage.global.error;

import java.util.List;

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
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

/**
 * 모든 예외를 오류 응답(ApiErrorResponse)으로 변환한다. 보안 필터에서 발생한 오류도 여기서 처리한다.
 * 거절한 요청(4xx와 501)은 DEBUG로, 처리하지 못한 예외(500)는 ERROR로 남긴다. 요청 본문은 남기지 않는다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(ApiException.class)
	public ResponseEntity<ApiErrorResponse> handleApi(ApiException e, HttpServletRequest request) {
		return respond(request, e.getErrorCode(), e.getMessage());
	}

	/** 요청 본문의 필드 검증 실패. 실패한 필드와 이유를 함께 반환한다. */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidBody(MethodArgumentNotValidException e,
			HttpServletRequest request) {
		List<FieldErrorDetail> fieldErrors = e.getBindingResult().getFieldErrors().stream()
				.map(error -> new FieldErrorDetail(error.getField(), error.getDefaultMessage()))
				.toList();
		// 실패한 필드의 이름만 남긴다. 값에는 비밀번호가 들어 있을 수 있다
		log.debug("{} {} → 400 VALIDATION_FAILED fields={}", request.getMethod(), request.getRequestURI(),
				fieldErrors.stream().map(FieldErrorDetail::field).toList());
		return ResponseEntity.badRequest().body(ApiErrorResponse.validation(fieldErrors));
	}

	/** 읽을 수 없는 본문, 형식이 맞지 않는 경로 변수 등 */
	@ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
			HandlerMethodValidationException.class })
	public ResponseEntity<ApiErrorResponse> handleBadRequest(Exception e, HttpServletRequest request) {
		return respond(request, ErrorCode.VALIDATION_FAILED);
	}

	@ExceptionHandler({ NoHandlerFoundException.class, NoResourceFoundException.class })
	public ResponseEntity<ApiErrorResponse> handleNotFound(Exception e, HttpServletRequest request) {
		return respond(request, ErrorCode.NOT_FOUND);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException e,
			HttpServletRequest request) {
		return respond(request, ErrorCode.METHOD_NOT_ALLOWED);
	}

	@ExceptionHandler(AuthenticationException.class)
	public ResponseEntity<ApiErrorResponse> handleUnauthenticated(AuthenticationException e,
			HttpServletRequest request) {
		return respond(request, ErrorCode.TOKEN_INVALID);
	}

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<ApiErrorResponse> handleAccessDenied(AccessDeniedException e, HttpServletRequest request) {
		return respond(request, ErrorCode.FORBIDDEN);
	}

	/**
	 * 위에서 처리하지 않은 예외. 스프링이 4xx 상태 코드를 정해 둔 예외는 그 상태 코드로 응답한다.
	 * 오류 코드는 404, 406, 415면 그 상태에 해당하는 코드를, 그 밖에는 VALIDATION_FAILED를 사용한다.
	 * 나머지 예외는 500 INTERNAL_ERROR로 응답하고 ERROR 로그를 남긴다.
	 */
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiErrorResponse> handleOthers(Exception e, HttpServletRequest request) {
		if (e instanceof ErrorResponse springError) {
			HttpStatusCode status = springError.getStatusCode();
			if (status.is4xxClientError()) {
				ErrorCode code = switch (status.value()) {
					case 404 -> ErrorCode.NOT_FOUND;
					case 406 -> ErrorCode.NOT_ACCEPTABLE;
					case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
					default -> ErrorCode.VALIDATION_FAILED;
				};
				log.debug("{} {} → {} {}", request.getMethod(), request.getRequestURI(), status.value(), code);
				return ResponseEntity.status(status).body(ApiErrorResponse.of(code, code.getMessage()));
			}
		}
		log.error("처리하지 못한 예외 {} {}", request.getMethod(), request.getRequestURI(), e);
		return respond(request, ErrorCode.INTERNAL_ERROR);
	}

	private ResponseEntity<ApiErrorResponse> respond(HttpServletRequest request, ErrorCode code) {
		return respond(request, code, code.getMessage());
	}

	private ResponseEntity<ApiErrorResponse> respond(HttpServletRequest request, ErrorCode code, String message) {
		if (code != ErrorCode.INTERNAL_ERROR) {
			log.debug("{} {} → {} {}", request.getMethod(), request.getRequestURI(), code.getStatus().value(), code);
		}
		return ResponseEntity.status(code.getStatus()).body(ApiErrorResponse.of(code, message));
	}
}
