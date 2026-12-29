CREATE TABLE identity.player_avatar (
    user_id uuid PRIMARY KEY,
    motif varchar(16) NOT NULL,
    ground varchar(16) NOT NULL,
    shared boolean NOT NULL DEFAULT false,
    CONSTRAINT ck_player_avatar_motif CHECK (motif IN (
        'controller', 'dpad', 'joystick', 'cartridge', 'sword', 'shield',
        'potion', 'die', 'spaceship', 'robot', 'gem', 'key')),
    CONSTRAINT ck_player_avatar_ground CHECK (ground IN (
        'night', 'ice', 'mint', 'sand', 'coral', 'mist'))
);

COMMENT ON TABLE identity.player_avatar IS
    'One preset illustration per account, kept across alias changes. Deleting it also withdraws its sharing choice.';
COMMENT ON COLUMN identity.player_avatar.shared IS
    'Effective only while the account has a published player_alias.';
