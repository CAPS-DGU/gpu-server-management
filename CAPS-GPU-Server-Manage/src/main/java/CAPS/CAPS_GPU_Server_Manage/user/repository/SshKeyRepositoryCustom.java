package CAPS.CAPS_GPU_Server_Manage.user.repository;

/** QueryDSL로 쓰는 SSH 키 쿼리 */
public interface SshKeyRepositoryCustom {

	/** 그 사용자의 키일 때만 지우고 지운 행 수를 돌려준다. 0이면 없는 키이거나 남의 키다. */
	long deleteOwned(Long userId, Long keyId);
}
