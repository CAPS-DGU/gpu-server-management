package CAPS.CAPS_GPU_Server_Manage.global.openapi;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;

/**
 * API 문서에 표시할 오류 코드. 컨트롤러 메서드에 지정하면 OpenApiConfig가 상태 코드별로 묶어 응답 목록에 추가한다.
 * 인증 오류와 입력 형식 오류처럼 여러 API에 공통인 코드는 OpenApiConfig가 경로를 보고 추가하므로 여기에 지정하지 않는다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiErrors {

	ErrorCode[] value();
}
