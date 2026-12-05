-- §62（2026-08-14）邀请活动日卡领取制：绑定成功不再当场激活体验，改为发日卡（pending），
-- 被邀请人在「我的」页点确定（POST /api/referral/trial/use）才生效，从确定那一刻起算。
-- 付费开通时该标记清零（以开通为准，未使用的日卡作废）。
ALTER TABLE users ADD COLUMN referral_trial_pending BIT NULL;
