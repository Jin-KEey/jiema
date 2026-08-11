-- ApiStation Flyway migration 15
-- Register Haozhuma as an inactive adapter; activation remains an explicit admin action.

INSERT INTO `provider` (
    `provider_code`, `provider_name`, `provider_type`, `base_url`,
    `priority`, `status`, `health_status`)
SELECT
    'HAOZHUMA', 'Haozhuma SMS', 'HTTP_API', 'https://api.haozhuma.com/sms/',
    110, 'INACTIVE', 'UNKNOWN'
WHERE NOT EXISTS (
    SELECT 1 FROM `provider` WHERE `provider_code` = 'HAOZHUMA'
);
