package CAPS.CAPS_GPU_Server_Manage.global.error;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 저장하거나 지우다 난 DB 무결성 오류가 어떤 제약에 걸린 것인지 가린다.
 * 사용자 오류로 바꿔 답할 제약만 골라내고, 나머지는 그대로 올려 500과 ERROR 로그로 드러나게 한다.
 */
public final class DbConstraints {

	private DbConstraints() {
	}

	/** 유일 제약. "있는지 확인하고 없으면 저장"하는 사이에 같은 값이 먼저 들어온 경우다. */
	public static boolean isUniqueViolation(DataIntegrityViolationException e) {
		return kindOf(e) == ConstraintKind.UNIQUE;
	}

	/** 외래 키. 다른 표가 참조하고 있는 행을 지우려 한 경우다. */
	public static boolean isForeignKeyViolation(DataIntegrityViolationException e) {
		return kindOf(e) == ConstraintKind.FOREIGN_KEY;
	}

	private static ConstraintKind kindOf(DataIntegrityViolationException e) {
		return e.getCause() instanceof ConstraintViolationException violation ? violation.getKind() : null;
	}
}
