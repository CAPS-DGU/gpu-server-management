package CAPS.CAPS_GPU_Server_Manage.user.repository;

/** QueryDSL로 작성하는 SSH 키 쿼리 */
public interface SshKeyRepositoryCustom {

	/** keyId가 userId의 키일 때만 삭제하고 삭제한 행 수를 반환한다. 0이면 없는 키이거나 다른 사용자의 키다. */
	long deleteOwned(Long userId, Long keyId);
}
