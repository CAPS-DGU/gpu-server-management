-- 크레딧 잔액은 0 아래로 내려가지 않는다(정상원 결정, 2026-12-03).
-- 지금까지는 실행 중에 잔액이 0 아래로 내려갈 수 있었다. 이제 정산은 남은 잔액까지만 차감하고,
-- 크레딧을 다 쓴 사용자의 인스턴스는 플랫폼이 중지한다(CreditStopJob).

-- 이미 0보다 작은 잔액은 0으로 맞춘다. 원장의 합이 잔액과 같아야 하므로 원장에도 조정 항목을 남긴다
INSERT INTO credit_transaction (user_id, type, amount, balance_after, memo)
SELECT id, 'ADJUST', -credit_balance, 0, '0보다 작은 잔액을 0으로 맞춤'
FROM users
WHERE credit_balance < 0;

UPDATE users SET credit_balance = 0 WHERE credit_balance < 0;

-- 코드에 빠뜨린 경로가 있어도 0보다 작은 잔액은 저장되지 않는다
ALTER TABLE users ADD CONSTRAINT ck_users_credit_balance CHECK (credit_balance >= 0);
