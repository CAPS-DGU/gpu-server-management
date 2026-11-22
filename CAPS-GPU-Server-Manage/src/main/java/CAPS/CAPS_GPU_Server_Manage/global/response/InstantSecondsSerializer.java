package CAPS.CAPS_GPU_Server_Manage.global.response;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.boot.jackson.JacksonComponent;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * 응답의 시각을 초 단위 ISO-8601 UTC 형식으로 출력한다(API 명세서 1.1). 예: 2026-11-17T05:00:13Z
 * DB에는 초 미만 단위까지 그대로 저장하고, 응답으로 출력할 때만 잘라 낸다. 모든 응답의 Instant에 적용된다.
 */
@JacksonComponent
public class InstantSecondsSerializer extends StdSerializer<Instant> {

	public InstantSecondsSerializer() {
		super(Instant.class);
	}

	@Override
	public void serialize(Instant value, JsonGenerator generator, SerializationContext context) {
		generator.writeString(value.truncatedTo(ChronoUnit.SECONDS).toString());
	}
}
