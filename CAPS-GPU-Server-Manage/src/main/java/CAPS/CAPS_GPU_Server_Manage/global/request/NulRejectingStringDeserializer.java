package CAPS.CAPS_GPU_Server_Manage.global.request;

import org.springframework.boot.jackson.JacksonComponent;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.StringDeserializer;

/**
 * 요청 본문의 문자열에 널 문자(U+0000)가 있으면 읽지 않는다. 400 VALIDATION_FAILED로 나간다.
 * PostgreSQL의 문자열은 널 문자를 담지 못해, 그대로 두면 조회나 저장을 하다 DB 오류가 난다.
 * JSON 본문에서 문자열로 읽는 모든 값에 적용된다(목록과 맵 안의 값 포함).
 * 맵의 키, JsonNode로 받는 본문, 쿼리 문자열로 받는 값에는 적용되지 않는다.
 */
@JacksonComponent
public class NulRejectingStringDeserializer extends StringDeserializer {

	@Override
	public String deserialize(JsonParser parser, DeserializationContext context) {
		String value = super.deserialize(parser, context);
		if (value != null && value.indexOf('\u0000') >= 0) {
			// 값은 메시지에 넣지 않는다. 비밀번호일 수 있다
			return context.reportInputMismatch(this, "널 문자가 포함된 문자열은 허용하지 않는다");
		}
		return value;
	}
}
