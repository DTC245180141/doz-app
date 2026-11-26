-- 0011_seed_online_unlock_keys.up.sql
-- Seed 10 device-bound Online Unlock Keys (SHA-256 hashes only; max_devices = 1)

INSERT INTO access_keys (key_hash, owner_note, max_devices, is_active)
VALUES
    ('6c35735d87d852efc330f6382444d5b07858512cc29a03cbcef71c8bd717488a', 'Online Unlock Key #01', 1, TRUE),
    ('1c6d2b5b3d560bc41268f5985863430ca0f8227e04f820a809c19212817d29c6', 'Online Unlock Key #02', 1, TRUE),
    ('bc5f8234ff6376a5ce0b51ec4eb617195ad4adcd61077758ba834675636f7a4e', 'Online Unlock Key #03', 1, TRUE),
    ('177e2b6d1f3dd494a8f3796f4c61b7f27fdaace7bcd7b02177202ae4fefd0581', 'Online Unlock Key #04', 1, TRUE),
    ('ec16f8f6ce5abf8f841ba01045e091b0333d7762533ce65fc4d506768b6738ab', 'Online Unlock Key #05', 1, TRUE),
    ('bec83725d4e62704b3ac2dd4e5d7944f1a87d15c834bd534729807ac27aad9c9', 'Online Unlock Key #06', 1, TRUE),
    ('2c507510d01fde19507a88d56fcd6bf9e813eed31b4c02d54c2251a989c63569', 'Online Unlock Key #07', 1, TRUE),
    ('c5368ccf0b697e18de618518c45813d6cc3624fc1eafc1244110f8d9d13e9f70', 'Online Unlock Key #08', 1, TRUE),
    ('f667e5795d3f542b02fd4af585ea3d99037b509f97ddb5974034cc2de785c033', 'Online Unlock Key #09', 1, TRUE),
    ('017de97a7b7d38f4c2e713697d44f3c9e7dc9640660476210732920d9a1c5607', 'Online Unlock Key #10', 1, TRUE)
ON CONFLICT (key_hash) DO NOTHING;
