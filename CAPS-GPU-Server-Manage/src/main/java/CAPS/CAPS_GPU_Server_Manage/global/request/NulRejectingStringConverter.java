package CAPS.CAPS_GPU_Server_Manage.global.request;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/**
 * 쿼리 문자열과 경로로 받는 문자열에 널 문자(U+0000)가 있으면 받지 않는다. 400 VALIDATION_FAILED로 나간다.
 * 본문의 문자열은 NulRejectingStringDeserializer가 막고, 본문 밖에서 오는 문자열은 여기서 막는다.
 * 컨트롤러가 String으로 받는 값(@RequestParam, @PathVariable 등)에 모두 적용된다.
 */
@Component
public class NulRejectingStringConverter implements Converter<String, String> {

	@Override
	public String convert(String source) {
		if (source.indexOf('\u0000') >= 0) {
			// 값은 메시지에 넣지 않는다
			throw new IllegalArgumentException("널 문자가 포함된 문자열은 허용하지 않는다");
		}
		return source;
	}
}
