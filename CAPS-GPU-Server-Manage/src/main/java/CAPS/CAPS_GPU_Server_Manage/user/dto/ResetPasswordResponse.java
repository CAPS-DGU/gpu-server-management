package CAPS.CAPS_GPU_Server_Manage.user.dto;

/** POST /admin/users/{userId}/reset-password 응답. 임시 비밀번호는 이 응답에서 한 번만 확인할 수 있다. */
public record ResetPasswordResponse(String temporaryPassword) {
}
