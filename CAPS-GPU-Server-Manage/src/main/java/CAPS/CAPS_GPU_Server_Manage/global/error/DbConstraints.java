package CAPS.CAPS_GPU_Server_Manage.global.error;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 저장이나 삭제 중에 발생한 DB 무결성 오류가 어떤 제약을 위반한 것인지 판별한다.
 * 호출한 쪽은 사용자 오류로 응답할 제약 위반만 처리하고, 나머지는 그대로 다시 던져 500 응답과 ERROR 로그로 드러나게 한다.
 */
public final class DbConstraints {

	private DbConstraints() {
	}

	/** 유니크 제약. "있는지 확인하고 없으면 저장"하는 사이에 같은 값이 먼저 저장된 경우다. */
	public static boolean isUniqueViolation(DataIntegrityViolationException e) {
		return kindOf(e) == ConstraintKind.UNIQUE;
	}

	/** 외래 키. 다른 테이블이 참조하는 행을 삭제하려 한 경우다. */
	public static boolean isForeignKeyViolation(DataIntegrityViolationException e) {
		return kindOf(e) == ConstraintKind.FOREIGN_KEY;
	}

	private static ConstraintKind kindOf(DataIntegrityViolationException e) {
		return e.getCause() instanceof ConstraintViolationException violation ? violation.getKind() : null;
	}
}
