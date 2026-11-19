package CAPS.CAPS_GPU_Server_Manage.global.response;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.boot.jackson.JacksonComponent;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * 응답의 시각을 초 단위의 ISO-8601 UTC로 내보낸다(API 명세서 1.1). 예: 2026-11-17T05:00:13Z
 * DB에는 초 아래 자리까지 그대로 두고, 응답으로 나갈 때만 자른다. 모든 응답의 Instant에 적용된다.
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
