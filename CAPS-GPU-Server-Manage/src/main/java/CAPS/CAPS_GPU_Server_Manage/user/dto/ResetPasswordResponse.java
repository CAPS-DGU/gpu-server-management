package CAPS.CAPS_GPU_Server_Manage.user.dto;

/** POST /admin/users/{userId}/reset-password 응답. 임시 비밀번호는 이 응답에서만 한 번 보인다. */
public record ResetPasswordResponse(String temporaryPassword) {
}
