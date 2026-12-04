/* 수동 적용. 기존 판정 및 프로필에는 NULL을 유지한다. */
ALTER TABLE `users`
    ADD COLUMN `profile_completed_version` INT NULL DEFAULT NULL;

ALTER TABLE `eligibility_results`
    ADD COLUMN `new_eligible_notification` BOOLEAN NULL DEFAULT NULL;
