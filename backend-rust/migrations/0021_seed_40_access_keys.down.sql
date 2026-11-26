-- 0021_seed_40_access_keys.down.sql
DELETE FROM access_keys
WHERE owner_note LIKE 'Access Key #% (SOULLINK-KEY-%)';
