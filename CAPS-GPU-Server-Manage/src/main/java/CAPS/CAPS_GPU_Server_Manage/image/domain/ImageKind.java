package CAPS.CAPS_GPU_Server_Manage.image.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 이미지 종류 */
@Schema(enumAsRef = true, description = """
		이미지 종류. `RUNTIME`은 실행용, `DEV`는 개발용(CUDA 컴파일러 포함)이다.""")
public enum ImageKind {
	/** 실행용 */
	RUNTIME,
	/** 개발용. CUDA 컴파일러가 들어 있다 */
	DEV
}
