-- 관리자의 계정 삭제(정상원 결정, 2026-12-03). 지금까지는 인스턴스 기록이나 크레딧 내역이 있는 계정을 삭제할 수 없었다.
-- 계정의 인스턴스 기록, 크레딧 내역, 알림은 서비스가 함께 지운다(AdminUserService.delete). 여기서는 그 삭제를 막던 참조를 고친다.

-- 삭제한 계정의 홈은 Runner가 NAS에서 이미지를 지울 때까지 행을 남겨 둔다(소유자 없음, 삭제 요청됨).
-- 지금까지는 계정과 함께 행이 지워져(ON DELETE CASCADE) 이미지를 지우라는 요청이 Runner에 가지 않았다
ALTER TABLE home_volume ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE home_volume DROP CONSTRAINT home_volume_user_id_fkey;
ALTER TABLE home_volume ADD CONSTRAINT home_volume_user_id_fkey
    FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;

-- 삭제한 계정이 관리자로서 남긴 부여와 조정은 받은 사람의 내역에 그대로 두고, 누가 했는지만 비운다
ALTER TABLE credit_transaction DROP CONSTRAINT credit_transaction_created_by_fkey;
ALTER TABLE credit_transaction ADD CONSTRAINT credit_transaction_created_by_fkey
    FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL;
