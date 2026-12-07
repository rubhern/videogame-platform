CREATE TABLE catalogue.wishlist_web_notice_opt_out (
    user_id uuid PRIMARY KEY
);

COMMENT ON TABLE catalogue.wishlist_web_notice_opt_out IS
    'Accounts that chose to disable in-app wishlist release notices. No row means enabled.';
