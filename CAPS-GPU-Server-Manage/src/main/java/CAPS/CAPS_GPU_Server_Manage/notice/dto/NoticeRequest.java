package CAPS.CAPS_GPU_Server_Manage.notice.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.notice.domain.NoticeKind;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = """
		공지 작성·수정. `kind`는 작성할 때만 쓰고 수정할 때는 무시한다. `startsAt`이 없으면 지금이다.
		점검은 `endsAt`이 필요하고, `endsAt`은 `startsAt`보다 뒤여야 한다.
		수정할 때 `titleEn`, `bodyEn`을 비워 보내면 영어 내용을 없앤다.""")
public record NoticeRequest(
		NoticeKind kind,
		@NotBlank(message = "제목을 입력해 주세요.") @Size(max = 120, message = "제목은 120자까지 입력할 수 있습니다.") String title,
		@Size(max = 2000, message = "내용은 2000자까지 입력할 수 있습니다.") String body,
		Instant startsAt,
		Instant endsAt,
		@Schema(description = "영어 제목(선택). 영어 화면에 보인다") @Size(max = 120, message = "영어 제목은 120자까지 입력할 수 있습니다.") String titleEn,
		@Schema(description = "영어 내용(선택)") @Size(max = 2000, message = "영어 내용은 2000자까지 입력할 수 있습니다.") String bodyEn) {
}
