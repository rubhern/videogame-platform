-- Preserve the operator's last choice for both lists without recording a new operator action.
-- Missing overrides continue to use the registered defaults.
INSERT INTO catalogue.product_setting (setting_key, setting_value, revision, changed_at, changed_by)
SELECT replace(setting_key, 'rankings.annual-', 'rankings.annual-indie-'),
       setting_value, revision, changed_at, changed_by
FROM catalogue.product_setting
WHERE setting_key IN ('rankings.annual-igdb-minimum-ratings', 'rankings.annual-community-minimum-ratings')
ON CONFLICT (setting_key) DO NOTHING;
