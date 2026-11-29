package CAPS.CAPS_GPU_Server_Manage.notice.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.notice.domain.Notice;
import CAPS.CAPS_GPU_Server_Manage.notice.domain.NoticeKind;
import CAPS.CAPS_GPU_Server_Manage.notice.domain.NoticeStage;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "공지. `stage`는 지금의 단계이고, `visible`은 지금 사용자에게 보이는지다(관리자 목록에서만 의미가 있다).")
public record NoticeResponse(Long id, NoticeKind kind, NoticeStage stage, boolean visible, String title, String body,
		@Schema(description = "영어 제목(없으면 null)") String titleEn, @Schema(description = "영어 내용(없으면 null)") String bodyEn,
		Instant startsAt, Instant endsAt, Instant resolvedAt, Instant updatedAt,
		@Schema(description = "작성한 관리자 이름(관리자 목록에서만)") String createdBy) {

	public static NoticeResponse of(Notice n, Instant now, boolean withAuthor) {
		return new NoticeResponse(n.getId(), n.getKind(), n.stageAt(now), n.visibleAt(now), n.getTitle(), n.getBody(),
				n.getTitleEn(), n.getBodyEn(), n.getStartsAt(), n.getEndsAt(), n.getResolvedAt(), n.getUpdatedAt(),
				withAuthor && n.getCreatedBy() != null ? n.getCreatedBy().getName() : null);
	}
}
